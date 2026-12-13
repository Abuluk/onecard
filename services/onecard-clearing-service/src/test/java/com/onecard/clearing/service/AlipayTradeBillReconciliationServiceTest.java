package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationProcessVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.PaymentAdapterReconciliationClient;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class AlipayTradeBillReconciliationServiceTest {
    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");

    @Autowired private AlipayTradeBillReconciliationService service;
    @Autowired private ReconciliationImportService imports;
    @Autowired private ReconciliationImportMapper importMapper;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private PaymentAdapterReconciliationClient payments;

    @Test
    void matchesAndPersistsARegisteredDetailAndReturnsTheSameOutcomeOnRetry() throws Exception {
        String runId = UUID.randomUUID().toString();
        byte[] file = detailCsv(runId);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "batch-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 1));
        PaymentReconciliationSnapshotVO snapshot = new PaymentReconciliationSnapshotVO(UUID.randomUUID(),
                "merchant-1", "trade-1", "0.01", Instant.parse("2026-12-12T08:00:00Z"),
                PaymentPlatformStatus.SUCCEEDED, PaymentAccountStatus.POSTED, UUID.randomUUID(), List.of());
        when(payments.findSnapshots("ALIPAY_PRECREATE_DEV", FROM, TO)).thenReturn(Result.success(List.of(snapshot)));
        MockMultipartFile upload = new MockMultipartFile("file", "alipay-trade.csv", "text/csv", file);

        ReconciliationProcessVO first = service.process(registered.importId(), upload, FROM, TO);
        ReconciliationProcessVO retry = service.process(registered.importId(), upload, FROM, TO);

        assertThat(first.status()).isEqualTo("MATCHED");
        assertThat(first.ruleVersion()).isEqualTo("alipay-reconciliation-v1");
        assertThat(first.sourceRowCount()).isEqualTo(1);
        assertThat(first.matchedCount()).isEqualTo(1);
        assertThat(first.differenceCount()).isZero();
        assertThat(retry).isEqualTo(first);
        verify(payments).findSnapshots("ALIPAY_PRECREATE_DEV", FROM, TO);
    }

    @Test
    void marksAnEmptySandboxTemplateAndRejectsBytesWithAChangedDigest() throws Exception {
        byte[] file = ("#sandbox-run=" + UUID.randomUUID() + "\r\n"
                + "#支付宝交易明细查询\r\n支付宝交易号,商户订单号,业务类型,订单金额（元）\r\n")
                .getBytes(GB18030);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "empty-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 0));

        ReconciliationProcessVO result = service.process(registered.importId(),
                new MockMultipartFile("file", "empty.csv", "text/csv", file), FROM, TO);

        assertThat(result.status()).isEqualTo("EMPTY_TEMPLATE");
        assertThat(result.emptyTemplate()).isTrue();
        assertThat(result.differenceCount()).isZero();
        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "changed.csv", "text/csv", detailCsv(UUID.randomUUID().toString())), FROM, TO))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsParsedRowCountsThatDifferFromTheImmutableRegistration() throws Exception {
        byte[] file = detailCsv(UUID.randomUUID().toString());
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        String batchId = "row-count-" + UUID.randomUUID();
        ReconciliationImport registered = imports.register(new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV",
                batchId, "vault://dev/alipay/" + batchId, digest, 2));

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "detail.csv", "text/csv", file), FROM, TO))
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
                batchId, "vault://dev/alipay/" + batchId, digest, 1));
        jdbc.update("UPDATE reconciliation_import SET rule_version = ? WHERE import_id = ?",
                "alipay-reconciliation-v2-unknown", registered.importId().toString());

        assertThatThrownBy(() -> service.process(registered.importId(),
                new MockMultipartFile("file", "detail.csv", "text/csv", file), FROM, TO))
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
