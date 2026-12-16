package com.onecard.clearing.service;

import com.onecard.clearing.vo.ReconciliationDifferenceVO;
import com.onecard.clearing.vo.ReconciliationProcessVO;
import com.onecard.clearing.entity.AlipayTradeBillRow;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.entity.ReconciliationMatch;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.clearing.mapper.ReconciliationMatchMapper;
import com.onecard.clearing.mapper.ReconciliationSourceSnapshotMapper;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.PaymentAdapterReconciliationClient;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AlipayTradeBillReconciliationService {
    private static final int PAYMENT_SNAPSHOT_PAGE_SIZE = 500;

    private final ReconciliationImportMapper imports;
    private final ReconciliationMatchMapper matches;
    private final AlipayTradeBillParser parser;
    private final AlipayReconciliationMatcher matcher;
    private final PaymentAdapterReconciliationClient payments;
    private final ReconciliationSourceSnapshotMapper sourceSnapshots;
    private final TransactionAccountReconciliationService transactionAccounts;
    private final JsonMapper json;
    private final Clock clock;

    @Autowired
    public AlipayTradeBillReconciliationService(ReconciliationImportMapper imports, ReconciliationMatchMapper matches,
            AlipayTradeBillParser parser, AlipayReconciliationMatcher matcher,
            PaymentAdapterReconciliationClient payments, ReconciliationSourceSnapshotMapper sourceSnapshots,
            TransactionAccountReconciliationService transactionAccounts, JsonMapper json) {
        this(imports, matches, parser, matcher, payments, sourceSnapshots, transactionAccounts, json, Clock.systemUTC());
    }

    AlipayTradeBillReconciliationService(ReconciliationImportMapper imports, ReconciliationMatchMapper matches,
            AlipayTradeBillParser parser, AlipayReconciliationMatcher matcher,
            PaymentAdapterReconciliationClient payments, ReconciliationSourceSnapshotMapper sourceSnapshots,
            TransactionAccountReconciliationService transactionAccounts, JsonMapper json, Clock clock) {
        this.imports = imports;
        this.matches = matches;
        this.parser = parser;
        this.matcher = matcher;
        this.payments = payments;
        this.sourceSnapshots = sourceSnapshots;
        this.transactionAccounts = transactionAccounts;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationProcessVO process(UUID importId, MultipartFile upload) {
        ReconciliationImport registration = imports.findByIdForUpdate(importId);
        if (registration == null) throw new BizException("NOT_FOUND", "Reconciliation import was not found");
        if (!ReconciliationImportService.ALIPAY_CHANNELS.contains(registration.channelId())) {
            throw new BizException("RECONCILIATION_CHANNEL_UNSUPPORTED", "Only Alipay trade bills can be parsed");
        }
        if (!ReconciliationImportService.ALIPAY_RECONCILIATION_RULE_VERSION.equals(registration.ruleVersion())) {
            throw new BizException("RECONCILIATION_RULE_UNSUPPORTED",
                    "The registered Alipay reconciliation rule is unsupported");
        }
        byte[] fileBytes = readFile(upload);
        verifyDigest(registration, fileBytes);
        if (!"REGISTERED".equals(registration.status())) {
            return toResponse(registration, matches.findByImport(importId), registration.status().equals("EMPTY_TEMPLATE"),
                    transactionAccounts.differences(importId));
        }
        Instant from = registration.from();
        Instant to = registration.to();
        if (from == null || to == null) {
            throw new BizException("RECONCILIATION_RANGE_MISSING",
                    "Reconciliation import has no persisted source range");
        }
        if (!from.isBefore(to) || java.time.Duration.between(from, to).compareTo(java.time.Duration.ofDays(2)) > 0) {
            throw new BizException("RECONCILIATION_RANGE_INVALID",
                    "Reconciliation range must be positive and at most two days");
        }

        List<AlipayTradeBillRow> rows = parser.parse(fileBytes);
        if (rows.isEmpty()) {
            imports.updateProcessingResult(importId, "EMPTY_TEMPLATE", 0, 0, now());
            return toResponse(imports.findByIdForUpdate(importId), List.of(), true, List.of());
        }
        if (registration.rowCount() != rows.size()) {
            throw new BizException("RECONCILIATION_ROW_COUNT_MISMATCH", "Parsed Alipay bill rows do not match the registered row count");
        }
        PaymentSnapshotRead paymentRead = paymentSnapshots(registration.channelId(), from, to);
        List<ReconciliationMatch> rowsWithMatches = matcher.match(importId, rows, paymentRead.items(), from, to);
        List<TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence> paymentOperations =
                paymentAccountOperations(paymentRead.items(), from, to);
        List<TransactionAccountReconciliationMatcher.Difference> sourceDifferences =
                transactionAccounts.reconcile(importId, from, to, paymentOperations);
        long billDifferenceCount = rowsWithMatches.stream()
                .filter(row -> !"MATCHED".equals(row.matchStatus())).count();
        int differenceCount = Math.toIntExact(billDifferenceCount);
        boolean requiresReview = differenceCount > 0 || !sourceDifferences.isEmpty();
        sourceSnapshots.insert(importId, "PAYMENT_ADAPTER", paymentRead.snapshotAt(),
                paymentRead.completeThrough(), paymentRead.complete(), paymentRead.items().size(),
                paymentRead.contentSha256(), now());
        matches.insertAll(importId, rowsWithMatches, now());
        String status = requiresReview ? "MANUAL_REVIEW" : "MATCHED";
        imports.updateProcessingResult(importId, status, rowsWithMatches.size() - (int) billDifferenceCount,
                differenceCount, now());
        return toResponse(imports.findByIdForUpdate(importId), rowsWithMatches, false, sourceDifferences);
    }

    private PaymentSnapshotRead paymentSnapshots(String channelId, Instant from, Instant to) {
        List<PaymentReconciliationSnapshotVO> snapshots = new ArrayList<>();
        UUID afterPaymentId = null;
        Instant snapshotAt = null;
        Instant completeThrough = null;
        while (true) {
            PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(channelId, from, to,
                    afterPaymentId, PAYMENT_SNAPSHOT_PAGE_SIZE, snapshotAt);
            Result<PaymentReconciliationSnapshotPageVO> result = payments.findSnapshots(query);
            if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
                throw new BizException(result == null || result.code() == null
                        ? "PAYMENT_ADAPTER_UNAVAILABLE" : result.code(),
                        "Payment reconciliation snapshots are unavailable");
            }
            PaymentReconciliationSnapshotPageVO page = result.data();
            if (page.snapshotAt() == null || (snapshotAt != null && !snapshotAt.equals(page.snapshotAt()))) {
                throw new BizException("PAYMENT_SNAPSHOT_INCONSISTENT",
                        "Payment reconciliation snapshot watermark changed during pagination");
            }
            if (page.completeThrough() == null || (completeThrough != null
                    && !completeThrough.equals(page.completeThrough()))) {
                throw new BizException("PAYMENT_SNAPSHOT_INCONSISTENT",
                        "Payment reconciliation completion watermark changed during pagination");
            }
            if (!page.complete() || page.completeThrough().isBefore(to)) {
                throw new BizException("PAYMENT_SNAPSHOT_INCOMPLETE",
                        "Payment reconciliation snapshot does not cover the requested range");
            }
            snapshots.addAll(page.items());
            if (!page.hasMore()) {
                if (page.nextPaymentId() != null) {
                    throw new BizException("PAYMENT_SNAPSHOT_CURSOR_INVALID",
                            "Payment reconciliation snapshot returned a cursor without more pages");
                }
                return new PaymentSnapshotRead(List.copyOf(snapshots), page.snapshotAt(),
                        page.completeThrough(), page.complete(), digest(snapshots));
            }
            if (page.items().isEmpty() || page.nextPaymentId() == null
                    || !page.nextPaymentId().equals(page.items().getLast().paymentId())
                    || (afterPaymentId != null && page.nextPaymentId().toString()
                            .compareTo(afterPaymentId.toString()) <= 0)) {
                throw new BizException("PAYMENT_SNAPSHOT_CURSOR_INVALID",
                        "Payment reconciliation snapshot returned an invalid cursor");
            }
            snapshotAt = page.snapshotAt();
            completeThrough = page.completeThrough();
            afterPaymentId = page.nextPaymentId();
        }
    }

    private String digest(List<PaymentReconciliationSnapshotVO> snapshots) {
        try {
            byte[] content = json.writeValueAsString(snapshots).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static List<TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence> paymentAccountOperations(
            List<PaymentReconciliationSnapshotVO> payments, Instant from, Instant to) {
        List<TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence> operations = new ArrayList<>();
        for (PaymentReconciliationSnapshotVO payment : payments) {
            boolean paymentInRange = inside(payment.paymentCompletedAt(), from, to);
            operations.add(new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                    payment.operationId(), null, "PAYMENT", payment.accountId(), payment.accountJournalId(),
                    new java.math.BigDecimal(payment.amount()), payment.currency().name(), paymentInRange,
                    payment.platformStatus() == com.onecard.payment.api.dto.PaymentPlatformStatus.SUCCEEDED
                            && payment.accountStatus() == PaymentAccountStatus.POSTED));
            for (var refund : payment.refunds()) {
                operations.add(new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                        refund.accountReversalOperationId(), payment.operationId(), "PAYMENT_REFUND",
                        payment.accountId(), null,
                        new java.math.BigDecimal(refund.amount()), payment.currency().name(),
                        inside(refund.updatedAt(), from, to),
                        refund.refundStatus() == PaymentRefundStatus.REVERSED
                                && refund.accountStatus() == PaymentAccountStatus.POSTED));
            }
        }
        return List.copyOf(operations);
    }

    private static boolean inside(Instant value, Instant from, Instant to) {
        return value != null && !value.isBefore(from) && value.isBefore(to);
    }

    private record PaymentSnapshotRead(List<PaymentReconciliationSnapshotVO> items, Instant snapshotAt,
            Instant completeThrough, boolean complete, String contentSha256) {
    }

    private static byte[] readFile(MultipartFile upload) {
        if (upload == null || upload.isEmpty() || upload.getSize() > 10L * 1024 * 1024) {
            throw new BizException("RECONCILIATION_FILE_INVALID", "Alipay trade bill must be between 1 byte and 10 MiB");
        }
        try {
            return upload.getBytes();
        } catch (IOException unavailable) {
            throw new BizException("RECONCILIATION_FILE_UNREADABLE", "Alipay trade bill could not be read");
        }
    }

    private static void verifyDigest(ReconciliationImport registration, byte[] fileBytes) {
        try {
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fileBytes));
            if (!digest.equalsIgnoreCase(registration.objectSha256())) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Uploaded Alipay trade bill does not match the registered digest");
            }
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static ReconciliationProcessVO toResponse(ReconciliationImport registration,
            List<ReconciliationMatch> rows, boolean emptyTemplate,
            List<TransactionAccountReconciliationMatcher.Difference> sourceDifferences) {
        List<ReconciliationDifferenceVO> differences = rows.stream()
                .filter(row -> !"MATCHED".equals(row.matchStatus()))
                .map(AlipayTradeBillReconciliationService::toBillDifference).toList();
        return new ReconciliationProcessVO(registration.importId(), registration.channelId(), registration.batchId(),
                registration.ruleVersion(), registration.status(), registration.rowCount(),
                registration.matchedCount(), registration.differenceCount(), sourceDifferences.size(),
                emptyTemplate, differences,
                sourceDifferences.stream().map(AlipayTradeBillReconciliationService::toSourceDifference).toList());
    }

    private static ReconciliationDifferenceVO toBillDifference(ReconciliationMatch row) {
        return new ReconciliationDifferenceVO(null, "PROVIDER_BILL", row.accountOperationId(),
                row.sourceRowNumber(), row.businessType(), row.merchantOrderNo(), row.providerTradeNo(),
                row.refundRequestNo(), row.providerAmount(), row.serviceFee(), row.paymentId(), row.refundId(),
                null, null, null, null, null, null, row.differenceCode(), null, null, null, null);
    }

    private static ReconciliationDifferenceVO toSourceDifference(
            TransactionAccountReconciliationMatcher.Difference difference) {
        return new ReconciliationDifferenceVO(difference.differenceId(), difference.recordType(),
                difference.operationId(), null, null, null, null, null, null, null, null, null,
                difference.accountId(), difference.sourceJournalId(), difference.accountJournalId(),
                difference.sourceAmount(), difference.accountAmount(), difference.currency(), difference.differenceCode(),
                difference.tenantId(), difference.terminalId(), difference.localSequence(), difference.messageId());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
