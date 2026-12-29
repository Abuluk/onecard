package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.account.api.dto.AccountPostedSpendingVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.dto.ChangeConsumptionDiscountStatusDTO;
import com.onecard.transaction.dto.PublishConsumptionDiscountDTO;
import com.onecard.transaction.mapper.ConsumptionDiscountMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConsumptionDiscountServiceTest {
    private static final UUID ACCOUNT = UUID.randomUUID();
    private ConsumptionDiscountService service;
    private AccountServiceClient accounts;
    private TransactionTemplate transaction;
    private JdbcTemplate jdbc;

    @BeforeEach
    void migrate() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        Flyway.configure().dataSource(source).load().migrate();
        jdbc = new JdbcTemplate(source);
        accounts = mock(AccountServiceClient.class);
        service = new ConsumptionDiscountService(new ConsumptionDiscountMapper(jdbc), accounts);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    @Test
    void activatesAndReactivatesTheSameDiscountWithoutRepricingItsInactivePeriod() {
        Instant start = Instant.now().minusSeconds(60);
        var rule = new PublishConsumptionDiscountDTO(UUID.randomUUID(), "Draft", new BigDecimal("80"), false, start, null,
                null, null, null);
        assertThat(transaction.execute(status -> service.saveDraft(rule, "tester")).canEnable()).isTrue();
        var enable = new ChangeConsumptionDiscountStatusDTO(UUID.randomUUID(), true);
        change(rule.operationId(), enable);
        var disable = new ChangeConsumptionDiscountStatusDTO(UUID.randomUUID(), false);
        change(rule.operationId(), disable);
        change(rule.operationId(), enable);
        assertThat(quote("disabled", Instant.now().plusSeconds(1)).ruleId()).isNull();
        var reenable = new ChangeConsumptionDiscountStatusDTO(UUID.randomUUID(), true);
        change(rule.operationId(), reenable);

        assertThat(quote("before-first-enable", start.plusSeconds(1)).ruleId()).isNull();
        assertThat(quote("first-enable", statusTime(enable)).ruleId()).isEqualTo(rule.operationId());
        assertThat(quote("between-enables", statusTime(disable)).ruleId()).isNull();
        assertThat(quote("after-second-enable", statusTime(reenable)).ruleId()).isEqualTo(rule.operationId());
        assertThat(quote("disabled", Instant.now().plusSeconds(2)).ruleId()).isNull();
    }

    @Test
    void exclusiveConflictIsValidatedOnEnableInsteadOfDraftCreation() {
        Instant start = Instant.now().plusSeconds(60);
        var active = publish("80", true, start, null);
        var draft = new PublishConsumptionDiscountDTO(UUID.randomUUID(), "Draft", new BigDecimal("90"), true, start, null,
                null, null, null);
        transaction.execute(status -> service.saveDraft(draft, "tester"));
        var enable = new ChangeConsumptionDiscountStatusDTO(UUID.randomUUID(), true);
        assertThatThrownBy(() -> change(draft.operationId(), enable))
                .isInstanceOf(BizException.class).hasMessageContaining("must not overlap");
        change(active.operationId(), new ChangeConsumptionDiscountStatusDTO(UUID.randomUUID(), false));
        change(draft.operationId(), enable);
        assertThat(quote("exclusive-now-selected", start).ruleId()).isEqualTo(draft.operationId());
    }

    private void change(UUID ruleId, ChangeConsumptionDiscountStatusDTO change) {
        transaction.execute(status -> service.changeStatus(ruleId, change, "tester"));
    }

    private Instant statusTime(ChangeConsumptionDiscountStatusDTO request) {
        return jdbc.queryForObject("SELECT create_time FROM consumption_discount_status WHERE operation_id = ?",
                Timestamp.class, request.operationId().toString()).toInstant();
    }

    @Test
    void picksLowestOrdinaryDiscountAndUsesExclusiveRuleDuringItsWindow() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var ordinary = publish("80.00", false, now, null);
        publish("90.00", false, now, null);
        Instant exclusiveStart = now.plusSeconds(60);
        Instant exclusiveEnd = now.plusSeconds(120);
        var exclusive = publish("85.00", true, exclusiveStart, exclusiveEnd);
        assertThatThrownBy(() -> publish("70.00", true, exclusiveStart.plusSeconds(1), null))
                .isInstanceOf(BizException.class).hasMessageContaining("must not overlap");
        assertThat(quote("before", now.plusSeconds(30)).ruleId()).isEqualTo(ordinary.operationId());
        assertThat(quote("before", now.plusSeconds(30)).discountedAmount()).isEqualByComparingTo("8.00");
        assertThat(quote("during", exclusiveStart).ruleId()).isEqualTo(exclusive.operationId());
        assertThat(quote("after", exclusiveEnd).ruleId()).isEqualTo(ordinary.operationId());
    }

    @Test
    void preservesSelectionAfterRetirementAndRejectsChangedAmount() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var rule = publish("79.95", false, now, null);
        var original = quote("payment", now.plusSeconds(2));
        assertThat(original.discountedAmount()).isEqualByComparingTo("8.00");
        transaction.executeWithoutResult(status -> service.retire(rule.operationId(), "tester"));
        assertThat(quote("payment", now.plusSeconds(10))).isEqualTo(original);
        assertThat(quote("new-payment", now.plusSeconds(10)).discountedAmount()).isEqualByComparingTo("10.00");
        assertThatThrownBy(() -> service.quote("payment", ACCOUNT, now, new BigDecimal("50.00"), false))
                .isInstanceOf(BizException.class).hasMessageContaining("purchase amount changed");
    }

    @Test
    void singlePurchaseThresholdAndPercentageAreComparedByActualPayable() {
        Instant now = Instant.now();
        var percentage = publish("80.00", false, now, null);
        var fixed = new PublishConsumptionDiscountDTO(UUID.randomUUID(), "满减", null, false, now, null,
                new BigDecimal("25"), new BigDecimal("100"), null);
        transaction.execute(status -> service.publish(fixed, "tester"));
        Instant at = now.plusSeconds(10);

        var below = service.quote("below", ACCOUNT, at, new BigDecimal("99.99"), false);
        assertThat(below.ruleId()).isEqualTo(percentage.operationId());
        var exact = service.quote("exact", ACCOUNT, at, new BigDecimal("100.00"), false);
        assertThat(exact.ruleId()).isEqualTo(fixed.operationId());
        assertThat(exact.discountedAmount()).isEqualByComparingTo("75.00");
        var above = service.quote("above", ACCOUNT, at, new BigDecimal("200.00"), false);
        assertThat(above.ruleId()).isEqualTo(percentage.operationId());
        assertThat(above.discountedAmount()).isEqualByComparingTo("160.00");
    }

    @Test
    void rollingThresholdUsesOnlyPriorPostedAmountsAndPreservesTheFirstQuote() {
        Instant now = Instant.now();
        var rule = new PublishConsumptionDiscountDTO(UUID.randomUUID(), "累计", new BigDecimal("70"), false, now, null,
                null, new BigDecimal("100"), 7);
        transaction.execute(status -> service.publish(rule, "tester"));
        Instant below = now.plusSeconds(10);
        var lookup = new AccountPostedSpendingQuery(below, List.of(7));
        when(accounts.getPostedSpending(ACCOUNT, lookup))
                .thenReturn(Result.success(new AccountPostedSpendingVO(ACCOUNT, Map.of(7, new BigDecimal("90")))))
                .thenReturn(Result.success(new AccountPostedSpendingVO(ACCOUNT, Map.of(7, new BigDecimal("100")))));
        var quote = service.quote("threshold-crossing", ACCOUNT, below, new BigDecimal("15"), false);
        assertThat(quote.ruleId()).isNull();
        assertThat(service.quote("threshold-crossing", ACCOUNT, below, new BigDecimal("15"), false)).isEqualTo(quote);

        Instant next = below.plusSeconds(1);
        when(accounts.getPostedSpending(ACCOUNT, new AccountPostedSpendingQuery(next, List.of(7))))
                .thenReturn(Result.success(new AccountPostedSpendingVO(ACCOUNT, Map.of(7, new BigDecimal("100")))));
        assertThat(quote("next", next).discountedAmount()).isEqualByComparingTo("7.00");
        assertThatThrownBy(() -> quote("lookup-failed", next.plusSeconds(1))).isInstanceOf(BizException.class)
                .hasMessageContaining("Could not confirm posted spending");
    }

    private PublishConsumptionDiscountDTO publish(String rate, boolean exclusive, Instant start, Instant end) {
        var request = new PublishConsumptionDiscountDTO(UUID.randomUUID(), "Test discount", new BigDecimal(rate),
                exclusive, start, end, null, null, null);
        transaction.executeWithoutResult(status -> service.publish(request, "tester"));
        return request;
    }

    private com.onecard.transaction.entity.ConsumptionDiscountQuote quote(String operation, Instant at) {
        return service.quote(operation, ACCOUNT, at, new BigDecimal("10.00"), false);
    }
}
