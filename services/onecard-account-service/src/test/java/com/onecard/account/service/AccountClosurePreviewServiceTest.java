package com.onecard.account.service;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.entity.AccountClosureJournalEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccountClosurePreviewServiceTest {
    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final UUID FIRST = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @Test
    void spendsSubsidyThenOldestRechargeAndDeductsRefundAgainstItsSource() {
        var result = AccountClosurePreviewService.replay(balance("100.00"), List.of(
                credit("first", FIRST, "70.00", 1),
                credit("second", SECOND, "120.00", 2),
                entry("subsidy", "CREDIT", null, "SUBSIDY_GRANT", null, "25.00", 3),
                entry("spend", "DEBIT", null, "DEVICE_CONSUMPTION", null, "-95.00", 4),
                entry("refund", "CREDIT_REVERSAL", "second", "PAYMENT_REFUND", null, "-20.00", 5)).iterator());
        assertThat(result.traceComplete()).isTrue();
        assertThat(result.manualReview()).isEqualTo("0.00");
        assertThat(result.traceableRecharge()).isEqualTo("100.00");
        assertThat(result.rechargeSources()).singleElement().satisfies(source -> {
            assertThat(source.paymentId()).isEqualTo(SECOND);
            assertThat(source.remainingAmount()).isEqualTo("100.00");
        });
    }

    @Test
    void retainsUnspentSubsidyForManualReview() {
        var result = AccountClosurePreviewService.replay(balance("75.00"), List.of(
                credit("first", FIRST, "70.00", 1),
                entry("subsidy", "CREDIT", null, "SUBSIDY_GRANT", null, "25.00", 2),
                entry("spend", "RESERVATION_SETTLEMENT", null, null, null, "-20.00", 3)).iterator());
        assertThat(result.traceableRecharge()).isEqualTo("70.00");
        assertThat(result.manualReview()).isEqualTo("5.00");
    }

    @Test
    void sendsUnreconciledOrAmbiguousBalancesToManualReview() {
        var mismatched = AccountClosurePreviewService.replay(balance("80.00"),
                List.of(credit("first", FIRST, "70.00", 1)).iterator());
        var ambiguous = AccountClosurePreviewService.replay(balance("85.00"), List.of(
                credit("first", FIRST, "70.00", 1),
                entry("unknown", "CREDIT", null, "OTHER", null, "20.00", 2),
                entry("spend", "DEBIT", null, null, null, "-5.00", 3)).iterator());
        assertThat(mismatched.rechargeSources()).isEmpty();
        assertThat(mismatched.manualReview()).isEqualTo("80.00");
        assertThat(ambiguous.rechargeSources()).isEmpty();
        assertThat(ambiguous.manualReview()).isEqualTo("85.00");
    }

    private static AccountBalanceVO balance(String amount) {
        return new AccountBalanceVO(UUID.randomUUID(), CurrencyCode.CNY, amount, amount, "0.00");
    }

    private static AccountClosureJournalEntry credit(String operation, UUID payment, String amount, long seconds) {
        return entry(operation, "CREDIT", null, "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment, amount, seconds);
    }

    private static AccountClosureJournalEntry entry(String operation, String type, String original, String source,
            String reference, String amount, long seconds) {
        return new AccountClosureJournalEntry(operation, type, original, source, reference, new BigDecimal(amount),
                START.plusSeconds(seconds));
    }
}
