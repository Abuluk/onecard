package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.vo.ReconciliationDifferenceVO;
import com.onecard.clearing.vo.ReconciliationProcessVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.PaymentAdapterReconciliationClient;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

@SpringBootTest
@ActiveProfiles("test")
class AlipayTradeBillReconciliationServiceTest {
    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");

    @Autowired private AlipayTradeBillReconciliationService service;
    @Autowired private ReconciliationImportService imports;
    @MockitoSpyBean private ReconciliationImportMapper importMapper;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private PaymentAdapterReconciliationClient payments;
    @MockitoBean private TransactionAccountReconciliationService transactionAccounts;

    @Test
    void matchesAndPersistsARegisteredDetailAndReturnsTheSameOutcomeOnRetry() throws Exception {
        String runId = UUID.randomUUID().toString();
        byte[] file = detailCsv(runId);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "batch-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        UUID paymentId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID accountJournalId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO snapshot = new PaymentReconciliationSnapshotVO(paymentId, "payment-operation-1",
                accountId, "merchant-1", "trade-1", "0.01", PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-12T08:00:00Z"),
                PaymentPlatformStatus.SUCCEEDED, PaymentAccountStatus.POSTED, accountJournalId, List.of());
        Instant snapshotAt = Instant.parse("2026-12-16T00:00:00Z");
        when(payments.findSnapshots(new PaymentReconciliationSnapshotQuery("ALIPAY_PRECREATE_DEV", FROM, TO,
                null, 500, null))).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                        List.of(snapshot), null, false, snapshotAt, TO, true)));
        MockMultipartFile upload = new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file);

        ReconciliationProcessVO first = service.process(registered.importId(), upload);
        ReconciliationProcessVO retry = service.process(registered.importId(), upload);

        assertThat(first.status()).isEqualTo("MATCHED");
        assertThat(first.ruleVersion()).isEqualTo("alipay-reconciliation-v1");
        assertThat(first.sourceRowCount()).isEqualTo(1);
        assertThat(first.matchedCount()).isEqualTo(1);
        assertThat(first.differenceCount()).isZero();
        assertThat(first.sourceDifferenceCount()).isZero();
        assertThat(first.sourceDifferences()).isEmpty();
        assertThat(retry).isEqualTo(first);
        var sourceSnapshot = jdbc.queryForMap("SELECT source_name AS SOURCE_NAME, snapshot_at AS SNAPSHOT_AT, "
                + "complete_through AS COMPLETE_THROUGH, is_complete AS IS_COMPLETE, record_count AS RECORD_COUNT, "
                + "content_sha256 AS CONTENT_SHA256 FROM reconciliation_source_snapshot WHERE import_id = ?",
                registered.importId().toString());
        assertThat(sourceSnapshot).containsEntry("SOURCE_NAME", "PAYMENT_ADAPTER")
                .containsEntry("IS_COMPLETE", true).containsEntry("RECORD_COUNT", 1);
        assertThat(sourceSnapshot.get("COMPLETE_THROUGH")).isEqualTo(java.sql.Timestamp.from(TO));
        assertThat(sourceSnapshot.get("CONTENT_SHA256").toString()).matches("[0-9a-f]{64}");
        assertThat(jdbc.queryForList("SELECT account_operation_id FROM reconciliation_match WHERE import_id = ? "
                        + "ORDER BY record_index", String.class, registered.importId().toString()))
                .containsExactly("payment-operation-1");
        verify(payments).findSnapshots(new PaymentReconciliationSnapshotQuery("ALIPAY_PRECREATE_DEV", FROM, TO,
                null, 500, null));
        org.mockito.Mockito.verify(transactionAccounts).reconcile(registered.importId(), FROM, TO, List.of(
                new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence("payment-operation-1",
                        null, "PAYMENT", accountId, accountJournalId, new java.math.BigDecimal("0.01"),
                        "CNY", true, true)));
    }

    @Test
    void readsAllPaymentPagesUsingTheSameSnapshotWatermarkBeforeMatching() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "paged-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        UUID firstPaymentId = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID secondPaymentId = UUID.fromString("10000000-0000-4000-8000-000000000002");
        UUID firstAccountId = UUID.randomUUID();
        UUID firstAccountJournalId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO first = new PaymentReconciliationSnapshotVO(firstPaymentId,
                "payment-operation-1", firstAccountId, "merchant-1", "trade-1", "0.01",
                PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-12T08:00:00Z"), PaymentPlatformStatus.SUCCEEDED,
                PaymentAccountStatus.POSTED, firstAccountJournalId, List.of());
        PaymentReconciliationSnapshotVO second = new PaymentReconciliationSnapshotVO(secondPaymentId,
                "payment-operation-2", UUID.randomUUID(), "merchant-2", "trade-2", "0.02",
                PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-11T08:00:00Z"), PaymentPlatformStatus.SUCCEEDED,
                PaymentAccountStatus.POSTED, UUID.randomUUID(), List.of());
        Instant snapshotAt = Instant.parse("2026-12-16T00:00:00Z");
        PaymentReconciliationSnapshotQuery firstQuery = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, null, 500, null);
        PaymentReconciliationSnapshotQuery secondQuery = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, firstPaymentId, 500, snapshotAt);
        when(payments.findSnapshots(firstQuery)).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                List.of(first), firstPaymentId, true, snapshotAt, TO, true)));
        when(payments.findSnapshots(secondQuery)).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                List.of(second), null, false, snapshotAt, TO, true)));
        when(transactionAccounts.reconcile(registered.importId(), FROM, TO, List.of(
                new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence("payment-operation-1",
                        null, "PAYMENT", firstAccountId, firstAccountJournalId, new java.math.BigDecimal("0.01"),
                        "CNY", true, true),
                new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence("payment-operation-2",
                        null, "PAYMENT", second.accountId(), second.accountJournalId(), new java.math.BigDecimal("0.02"),
                        "CNY", false, true)))).thenReturn(List.of(
                new TransactionAccountReconciliationMatcher.Difference(null, "offline-1",
                        com.onecard.transaction.api.dto.TransactionReconciliationType.OFFLINE_CONSUMPTION.name(),
                        UUID.randomUUID(), null, null, new java.math.BigDecimal("1.00"), null, "CNY",
                        "OFFLINE_ACCOUNT_JOURNAL_MISSING", "tenant-a", "terminal-a", 1L, UUID.randomUUID())));

        ReconciliationProcessVO result = service.process(registered.importId(),
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file));

        assertThat(result.status()).isEqualTo("MANUAL_REVIEW");
        assertThat(result.matchedCount()).isEqualTo(1);
        assertThat(result.differenceCount()).isZero();
        assertThat(result.sourceDifferenceCount()).isEqualTo(1);
        assertThat(result.sourceDifferences()).hasSize(1)
                .extracting(ReconciliationDifferenceVO::differenceCode)
                .containsExactly("OFFLINE_ACCOUNT_JOURNAL_MISSING");
        verify(payments).findSnapshots(firstQuery);
        verify(payments).findSnapshots(secondQuery);
    }

    @Test
    void keepsBillAndSourceDifferenceTotalsConsistentInTheBatchResult() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "combined-differences-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        UUID paymentId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID accountJournalId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO payment = new PaymentReconciliationSnapshotVO(paymentId,
                "payment-operation-1", accountId, "merchant-1", "trade-provider-mismatch", "0.01",
                PaymentCreditCurrency.CNY, Instant.parse("2026-12-12T08:00:00Z"),
                PaymentPlatformStatus.SUCCEEDED, PaymentAccountStatus.POSTED, accountJournalId, List.of());
        PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, null, 500, null);
        when(payments.findSnapshots(query)).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                List.of(payment), null, false, Instant.parse("2026-12-16T00:00:00Z"), TO, true)));
        when(transactionAccounts.reconcile(registered.importId(), FROM, TO, List.of(
                new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence("payment-operation-1",
                        null, "PAYMENT", accountId, accountJournalId, new java.math.BigDecimal("0.01"),
                        "CNY", true, true)))).thenReturn(List.of(new TransactionAccountReconciliationMatcher.Difference(
                null, "offline-operation-1",
                com.onecard.transaction.api.dto.TransactionReconciliationType.OFFLINE_CONSUMPTION.name(),
                accountId, null, null, new java.math.BigDecimal("1.00"), null, "CNY",
                "OFFLINE_ACCOUNT_JOURNAL_MISSING", "tenant-a", "terminal-a", 7L, UUID.randomUUID())));

        ReconciliationProcessVO result = service.process(registered.importId(),
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file));

        assertThat(result.status()).isEqualTo("MANUAL_REVIEW");
        assertThat(result.sourceRowCount()).isEqualTo(1);
        assertThat(result.matchedCount() + result.differenceCount()).isEqualTo(result.sourceRowCount());
        assertThat(result.differenceCount()).isEqualTo(result.differences().size()).isEqualTo(1);
        assertThat(result.sourceDifferenceCount()).isEqualTo(result.sourceDifferences().size()).isEqualTo(1);
        assertThat(result.differences()).extracting(ReconciliationDifferenceVO::differenceCode)
                .containsExactly("PROVIDER_TRADE_NO_MISMATCH");
        assertThat(result.sourceDifferences()).extracting(ReconciliationDifferenceVO::differenceCode)
                .containsExactly("OFFLINE_ACCOUNT_JOURNAL_MISSING");
        assertThat(jdbc.queryForObject("SELECT row_count FROM reconciliation_import WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT difference_count FROM reconciliation_import WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isEqualTo(1);
    }

    @Test
    void refusesToPersistMatchesWhenThePaymentSnapshotIsIncomplete() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "incomplete-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        Instant snapshotAt = TO.minusSeconds(60);
        PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, null, 500, null);
        when(payments.findSnapshots(query)).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                List.of(), null, false, snapshotAt, snapshotAt, false)));

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("does not cover");

        assertThat(importMapper.findByIdForUpdate(registered.importId()).status()).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
    }

    @Test
    void leavesAnImportRegisteredWhenThePaymentSourceIsUnavailable() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "unavailable-payment-source-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        when(payments.findSnapshots(any(PaymentReconciliationSnapshotQuery.class)))
                .thenReturn(Result.failure("PAYMENT_ADAPTER_UNAVAILABLE", "Payment service is unavailable"));

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("snapshots are unavailable");

        assertThat(importMapper.findByIdForUpdate(registered.importId()).status()).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
    }

    @Test
    void refusesToCommitPaymentMatchesWhenTransactionOrAccountSnapshotIsIncomplete() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "incomplete-owned-source-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        UUID accountId = UUID.randomUUID();
        UUID accountJournalId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO snapshot = new PaymentReconciliationSnapshotVO(UUID.randomUUID(),
                "payment-operation-incomplete-source", accountId, "merchant-1", "trade-1", "0.01",
                PaymentCreditCurrency.CNY, Instant.parse("2026-12-12T08:00:00Z"),
                PaymentPlatformStatus.SUCCEEDED, PaymentAccountStatus.POSTED, accountJournalId, List.of());
        when(payments.findSnapshots(any(PaymentReconciliationSnapshotQuery.class)))
                .thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(List.of(snapshot), null, false,
                        Instant.parse("2026-12-16T00:00:00Z"), TO, true)));
        doThrow(new BizException("TRANSACTION_RECONCILIATION_INCOMPLETE",
                "Transaction reconciliation snapshot does not cover the requested range"))
                .when(transactionAccounts).reconcile(eq(registered.importId()), eq(FROM), eq(TO),
                        any());

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("does not cover the requested range");

        assertThat(importMapper.findByIdForUpdate(registered.importId()).status()).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
    }

    @Test
    void rollsBackPersistedEvidenceAndRetriesAnInterruptedBatchFromTheSealedInput() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "recovery-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        UUID paymentId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID accountJournalId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO snapshot = new PaymentReconciliationSnapshotVO(paymentId,
                "payment-operation-recovery", accountId, "merchant-1", "trade-1", "0.01",
                PaymentCreditCurrency.CNY, Instant.parse("2026-12-12T08:00:00Z"),
                PaymentPlatformStatus.SUCCEEDED, PaymentAccountStatus.POSTED, accountJournalId, List.of());
        PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, null, 500, null);
        when(payments.findSnapshots(query)).thenReturn(Result.success(new PaymentReconciliationSnapshotPageVO(
                List.of(snapshot), null, false, Instant.parse("2026-12-16T00:00:00Z"), TO, true)));
        doThrow(new IllegalStateException("simulated interruption before terminal status commit"))
                .doCallRealMethod().when(importMapper).updateProcessingResult(
                        eq(registered.importId()), eq("MATCHED"), eq(1), eq(0), any(Instant.class));
        MockMultipartFile upload = new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file);

        assertThatThrownBy(() -> service.process(registered.importId(), upload))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("simulated interruption");

        assertThat(importMapper.findByIdForUpdate(registered.importId()).status()).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isZero();

        ReconciliationProcessVO retry = service.process(registered.importId(), upload);

        assertThat(retry.status()).isEqualTo("MATCHED");
        assertThat(retry.matchedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, registered.importId().toString())).isEqualTo(1);
        verify(payments, times(2)).findSnapshots(query);
    }

    @Test
    void keepsReturningExistingCompletedImportsThatPrecedePersistedRanges() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        UUID importId = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, status, create_time, update_time, matched_count, difference_count, rule_version) "
                        + "VALUES (?, 'ALIPAY_PRECREATE_DEV', ?, ?, ?, 1, 'MATCHED', CURRENT_TIMESTAMP(6), "
                        + "CURRENT_TIMESTAMP(6), 1, 0, 'alipay-reconciliation-v1')",
                importId.toString(), "legacy-" + importId, "vault://legacy/" + importId, digest);
        jdbc.update("INSERT INTO reconciliation_match (match_id, import_id, record_index, source_row_number, "
                        + "business_type, merchant_order_no, provider_trade_no, provider_amount, service_fee, "
                        + "match_status, create_time) VALUES (?, ?, 1, 3, '交易', 'merchant-1', 'trade-1', "
                        + "0.01, 0.00, 'MATCHED', CURRENT_TIMESTAMP(6))",
                UUID.randomUUID().toString(), importId.toString());

        ReconciliationProcessVO result = service.process(importId,
                new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file));

        assertThat(result.status()).isEqualTo("MATCHED");
        assertThat(result.matchedCount()).isEqualTo(1);
        assertThat(result.differences()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, importId.toString())).isZero();
    }

    @Test
    void marksAnEmptySandboxTemplateAndRejectsBytesWithAChangedDigest() throws Exception {
        byte[] file = ("#sandbox-run=" + UUID.randomUUID() + "\r\n"
                + "#支付宝交易明细查询\r\n支付宝交易号,商户订单号,业务类型,订单金额（元）\r\n")
                .getBytes(GB18030);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "empty-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 0, FROM, TO));

        ReconciliationProcessVO result = service.process(registered.importId(),
                new MockMultipartFile("file", "empty.csv", "text/csv", file));

        assertThat(result.status()).isEqualTo("EMPTY_TEMPLATE");
        assertThat(result.emptyTemplate()).isTrue();
        assertThat(result.differenceCount()).isZero();
        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "changed.csv", "text/csv", detailCsv(UUID.randomUUID().toString()))))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsParsedRowCountsThatDifferFromTheImmutableRegistration() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "row-count-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 2, FROM, TO));

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "detail.csv", "text/csv", file)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("registered row count");
        assertThat(importMapper.findByIdForUpdate(registered.importId()).status()).isEqualTo("REGISTERED");
    }

    @Test
    void refusesToProcessAnImportWithAnUnsupportedRuleVersion() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "unsupported-rule-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1, FROM, TO));
        jdbc.update("UPDATE reconciliation_import SET rule_version = ? WHERE import_id = ?",
                "alipay-reconciliation-v2-unknown", registered.importId().toString());

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "detail.csv", "text/csv", file)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("rule is unsupported");
    }

    private static byte[] detailCsv(String runId) {
        String value = "#支付宝交易明细查询\r\n"
                + "支付宝交易号,商户订单号,业务类型,商品名称,完成时间,订单金额（元）,服务费（元）,退款批次号/请求号\r\n"
                + "trade-1,merchant-1,交易,充值-" + runId + ",2026-12-12 16:00:00,0.01,0.00,\r\n";
        return value.getBytes(GB18030);
    }
}
