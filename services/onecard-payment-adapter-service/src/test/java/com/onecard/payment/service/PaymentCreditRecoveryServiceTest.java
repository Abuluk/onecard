package com.onecard.payment.service;

import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.mapper.PaymentCreditMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PaymentCreditRecoveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T01:00:00Z");
    private PaymentCreditMapper mapper;
    private PaymentCreditService service;
    private String operationId;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        mapper = new PaymentCreditMapper(new JdbcTemplate(source));
        service = mock(PaymentCreditService.class);
        operationId = UUID.randomUUID().toString();
        mapper.insert(new PaymentCreditConfirmationDTO(operationId, UUID.randomUUID(), "2.00",
                PaymentCreditCurrency.CNY, "AGGREGATOR", operationId), NOW.minusSeconds(30));
    }

    @Test
    void oneWorkerOwnsTheLeaseAndSchedulesAVisibleRetry() {
        var tasks = new ArrayList<Runnable>();
        var recovery = new PaymentCreditRecoveryService(mapper, service, Clock.fixed(NOW, ZoneOffset.UTC), tasks::add);
        recovery.recoverNext();
        recovery.recoverNext();
        assertThat(tasks).hasSize(1);
        tasks.getFirst().run();
        verify(service).advance(operationId);
        assertThat(mapper.nextRecoveryBatch(NOW.plusSeconds(4), 10)).isEmpty();
        assertThat(mapper.nextRecoveryBatch(NOW.plusSeconds(5), 10)).containsExactly(operationId);
    }
}
