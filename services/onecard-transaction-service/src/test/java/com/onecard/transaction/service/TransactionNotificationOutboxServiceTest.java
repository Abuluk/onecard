package com.onecard.transaction.service;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.TransactionNotificationOutboxMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

class TransactionNotificationOutboxServiceTest {
    @Test
    void recordsStableEventIdentityForACommittedTransactionState() {
        TransactionNotificationOutboxMapper mapper = Mockito.mock(TransactionNotificationOutboxMapper.class);
        when(mapper.nextVersion("operation-1")).thenReturn(1L);
        TransactionNotificationOutboxService service = new TransactionNotificationOutboxService(mapper,
                JsonMapper.builder().build(), Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC), "tenant-a");
        TransactionDebit debit = new TransactionDebit("operation-1", UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("12.50"), CurrencyCode.CNY, "POS", "source-1", Instant.parse("2026-12-15T00:00:00Z"),
                TransactionDebit.State.DEBIT_PENDING, null, null, TransactionDebit.AccountProtocol.COMMAND, null);

        service.record(debit, TransactionDebit.State.COMPLETED, null);

        verify(mapper).insert(eq("transaction-notification:operation-1:1"), eq("operation-1"), eq(1L),
                Mockito.contains("CONSUMPTION_RECEIPT"), Mockito.any());
    }
}
