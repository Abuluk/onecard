package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationDifferenceVO;
import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationProcessVO;
import com.onecard.clearing.entity.AlipayTradeBillRow;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.entity.ReconciliationMatch;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.clearing.mapper.ReconciliationMatchMapper;
import com.onecard.common.exception.BizException;
import com.onecard.payment.api.PaymentAdapterReconciliationClient;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AlipayTradeBillReconciliationService {
    private final ReconciliationImportMapper imports;
    private final ReconciliationMatchMapper matches;
    private final AlipayTradeBillParser parser;
    private final AlipayReconciliationMatcher matcher;
    private final PaymentAdapterReconciliationClient payments;
    private final Clock clock;

    @Autowired
    public AlipayTradeBillReconciliationService(ReconciliationImportMapper imports, ReconciliationMatchMapper matches,
            AlipayTradeBillParser parser, AlipayReconciliationMatcher matcher,
            PaymentAdapterReconciliationClient payments) {
        this(imports, matches, parser, matcher, payments, Clock.systemUTC());
    }

    AlipayTradeBillReconciliationService(ReconciliationImportMapper imports, ReconciliationMatchMapper matches,
            AlipayTradeBillParser parser, AlipayReconciliationMatcher matcher,
            PaymentAdapterReconciliationClient payments, Clock clock) {
        this.imports = imports;
        this.matches = matches;
        this.parser = parser;
        this.matcher = matcher;
        this.payments = payments;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationProcessVO process(UUID importId, MultipartFile upload, Instant from, Instant to) {
        ReconciliationImport registration = imports.findByIdForUpdate(importId);
        if (registration == null) throw new BizException("NOT_FOUND", "Reconciliation import was not found");
        if (!ReconciliationImportService.ALIPAY_CHANNELS.contains(registration.channelId())) {
            throw new BizException("RECONCILIATION_CHANNEL_UNSUPPORTED", "Only Alipay trade bills can be parsed");
        }
        if (!ReconciliationImportService.ALIPAY_RECONCILIATION_RULE_VERSION.equals(registration.ruleVersion())) {
            throw new BizException("RECONCILIATION_RULE_UNSUPPORTED",
                    "The registered Alipay reconciliation rule is unsupported");
        }
        if (from == null || to == null || !from.isBefore(to) || ChronoUnit.DAYS.between(from, to) > 2) {
            throw new BizException("RECONCILIATION_RANGE_INVALID",
                    "Reconciliation range must be positive and at most two days");
        }
        byte[] fileBytes = readFile(upload);
        verifyDigest(registration, fileBytes);
        if (!"REGISTERED".equals(registration.status())) {
            return toResponse(registration, matches.findByImport(importId), registration.status().equals("EMPTY_TEMPLATE"));
        }

        List<AlipayTradeBillRow> rows = parser.parse(fileBytes);
        if (rows.isEmpty()) {
            imports.updateProcessingResult(importId, "EMPTY_TEMPLATE", 0, 0, now());
            return toResponse(imports.findByIdForUpdate(importId), List.of(), true);
        }
        if (registration.rowCount() != rows.size()) {
            throw new BizException("RECONCILIATION_ROW_COUNT_MISMATCH", "Parsed Alipay bill rows do not match the registered row count");
        }
        com.onecard.common.result.Result<List<PaymentReconciliationSnapshotVO>> snapshotResult =
                payments.findSnapshots(registration.channelId(), from, to);
        if (snapshotResult == null || !"SUCCESS".equals(snapshotResult.code()) || snapshotResult.data() == null) {
            throw new BizException(snapshotResult == null || snapshotResult.code() == null
                    ? "PAYMENT_ADAPTER_UNAVAILABLE" : snapshotResult.code(),
                    "Payment reconciliation snapshots are unavailable");
        }
        List<PaymentReconciliationSnapshotVO> snapshots = snapshotResult.data();
        List<ReconciliationMatch> rowsWithMatches = matcher.match(importId, rows, snapshots, from, to);
        long differenceCount = rowsWithMatches.stream().filter(row -> !"MATCHED".equals(row.matchStatus())).count();
        matches.insertAll(importId, rowsWithMatches, now());
        String status = differenceCount == 0 ? "MATCHED" : "MANUAL_REVIEW";
        imports.updateProcessingResult(importId, status, rowsWithMatches.size() - (int) differenceCount,
                (int) differenceCount, now());
        return toResponse(imports.findByIdForUpdate(importId), rowsWithMatches, false);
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
            List<ReconciliationMatch> rows, boolean emptyTemplate) {
        List<ReconciliationDifferenceVO> differences = rows.stream()
                .filter(row -> !"MATCHED".equals(row.matchStatus()))
                .map(row -> new ReconciliationDifferenceVO(row.sourceRowNumber(), row.businessType(),
                        row.merchantOrderNo(), row.providerTradeNo(), row.differenceCode())).toList();
        return new ReconciliationProcessVO(registration.importId(), registration.channelId(), registration.batchId(),
                registration.ruleVersion(), registration.status(), registration.rowCount(),
                registration.matchedCount(), registration.differenceCount(), emptyTemplate, differences);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
