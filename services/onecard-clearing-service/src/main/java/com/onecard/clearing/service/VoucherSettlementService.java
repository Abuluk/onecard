package com.onecard.clearing.service;

import com.onecard.clearing.dto.CreateVoucherSettlementBatchDTO;
import com.onecard.clearing.dto.RecordVoucherSettlementPaymentDTO;
import com.onecard.clearing.mapper.VoucherSettlementMapper;
import com.onecard.clearing.vo.VoucherSettlementBatchPageVO;
import com.onecard.clearing.vo.VoucherSettlementBatchVO;
import com.onecard.clearing.vo.VoucherSettlementItemPageVO;
import com.onecard.clearing.vo.VoucherSettlementItemVO;
import com.onecard.clearing.vo.VoucherSettlementPaymentVO;
import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotVO;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VoucherSettlementService {
    private final VoucherRedemptionSnapshotReader snapshots;
    private final VoucherSettlementMapper settlements;

    public VoucherSettlementService(VoucherRedemptionSnapshotReader snapshots, VoucherSettlementMapper settlements) {
        this.snapshots = snapshots;
        this.settlements = settlements;
    }

    @Transactional(readOnly = true)
    public VoucherSettlementBatchPageVO list(LocalDate businessDay, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BizException("VALIDATION_ERROR", "Voucher settlement page is invalid");
        }
        return settlements.page(businessDay, page, size);
    }

    @Transactional(readOnly = true)
    public VoucherSettlementItemPageVO items(UUID batchId, int page, int size) {
        requireBatch(batchId);
        if (page < 0 || size < 1 || size > 100) {
            throw new BizException("VALIDATION_ERROR", "Voucher settlement item page is invalid");
        }
        return settlements.items(batchId, page, size);
    }

    @Transactional(readOnly = true)
    public List<VoucherSettlementPaymentVO> payments(UUID batchId) {
        requireBatch(batchId);
        return settlements.payments(batchId);
    }

    @Transactional
    public VoucherSettlementBatchVO create(CreateVoucherSettlementBatchDTO request, String actor) {
        String operationId = request.operationId().toString();
        String requestHash = hash(request.businessDay().toString(),
                request.supersedesBatchId() == null ? "" : request.supersedesBatchId().toString(),
                request.recheckReason() == null ? "" : request.recheckReason().trim());
        VoucherSettlementMapper.Operation repeated = settlements.findOperation(operationId);
        if (repeated != null) {
            if (!repeated.requestHash().equals(requestHash)
                    || !"VOUCHER_SETTLEMENT_CREATED".equals(repeated.action())
                    || !"VOUCHER_SETTLEMENT".equals(repeated.entityType())) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Clearing operation ID was used for another request");
            }
            VoucherSettlementBatchVO batch = settlements.batch(UUID.fromString(repeated.entityId()));
            if (batch == null || !batch.businessDay().equals(request.businessDay())) {
                throw new BizException("VOUCHER_SETTLEMENT_NOT_FOUND", "Settlement batch was not found");
            }
            return batch;
        }
        Instant from = ClearingBusinessDay.from(request.businessDay());
        Instant to = ClearingBusinessDay.to(request.businessDay());
        if (to.isAfter(Instant.now())) {
            throw new BizException("VOUCHER_SETTLEMENT_DAY_NOT_COMPLETE",
                    "A voucher settlement batch can be generated after the business day is complete");
        }
        VoucherSettlementBatchVO previous = settlements.latestForUpdate(request.businessDay());
        int revision = 0;
        if (previous != null && request.supersedesBatchId() == null) {
            throw new BizException("VOUCHER_SETTLEMENT_RECHECK_REQUIRED",
                    "A new settlement revision must reference the latest batch and state a recheck reason");
        }
        if (request.supersedesBatchId() != null) {
            if (previous == null || !request.supersedesBatchId().equals(previous.batchId())) {
                throw new BizException("VOUCHER_SETTLEMENT_REVISION_CONFLICT",
                        "Only the latest settlement batch can be superseded");
            }
            if (request.recheckReason() == null || request.recheckReason().isBlank()) {
                throw new BizException("VOUCHER_SETTLEMENT_RECHECK_REASON_REQUIRED",
                        "A recheck reason is required for a new settlement revision");
            }
            if (Instant.now().isAfter(ClearingBusinessDay.recheckDeadline(request.businessDay()))) {
                throw new BizException("VOUCHER_SETTLEMENT_RECHECK_EXPIRED",
                        "The voucher settlement source recheck window has expired");
            }
            revision = previous.revision() + 1;
        }
        VoucherRedemptionSnapshotReader.SourceRead source = snapshots.read(from, to);
        UUID batchId = UUID.randomUUID();
        try {
            persist(request, actor, requestHash, previous, revision, batchId, source);
        } catch (DuplicateKeyException conflict) {
            VoucherSettlementMapper.Operation retried = settlements.findOperation(operationId);
            if (retried == null) throw conflict;
            requireSameOperation(retried, requestHash, "VOUCHER_SETTLEMENT_CREATED", "VOUCHER_SETTLEMENT",
                    request.businessDay().toString());
            VoucherSettlementBatchVO repeatedBatch = settlements.batch(UUID.fromString(retried.entityId()));
            if (repeatedBatch == null) throw conflict;
            return repeatedBatch;
        }
        return settlements.batch(batchId);
    }

    @Transactional
    public VoucherSettlementPaymentVO recordPayment(UUID itemId, RecordVoucherSettlementPaymentDTO request,
            String actor) {
        String operationId = request.operationId().toString();
        String requestHash = hash(itemId.toString(), request.amount().toPlainString(), request.paymentReference().trim(),
                request.paidAt().toString(), request.comment().trim());
        VoucherSettlementMapper.Operation repeated = settlements.findOperation(operationId);
        if (repeated != null) {
            requireSameOperation(repeated, requestHash, "VOUCHER_SETTLEMENT_PAYMENT_RECORDED",
                    "VOUCHER_SETTLEMENT_ITEM", itemId.toString());
            VoucherSettlementPaymentVO payment = settlements.paymentByOperation(operationId);
            if (payment == null) throw new BizException("VOUCHER_SETTLEMENT_PAYMENT_NOT_FOUND",
                    "Payment proof was not found");
            return payment;
        }
        VoucherSettlementItemVO item = settlements.item(itemId);
        if (item == null) throw new BizException("VOUCHER_SETTLEMENT_ITEM_NOT_FOUND", "Settlement item was not found");
        VoucherSettlementBatchVO batch = requireBatch(item.batchId());
        settlements.lockBatch(batch.batchId());
        VoucherSettlementBatchVO latest = settlements.latest(batch.businessDay());
        if (!item.batchId().equals(latest.batchId())) {
            throw new BizException("VOUCHER_SETTLEMENT_REVISION_SUPERSEDED",
                    "Payment proof must be recorded against the latest settlement revision");
        }
        settlements.lockOriginItem(item.originItemId());
        item = settlements.item(itemId);
        BigDecimal alreadyPaid = settlements.paidAmount(item.originItemId());
        BigDecimal payable = new BigDecimal(item.voucherAmount());
        if (alreadyPaid.add(request.amount()).compareTo(payable) > 0) {
            throw new BizException("VOUCHER_SETTLEMENT_PAYMENT_EXCEEDS_PAYABLE",
                    "Recorded offline payments cannot exceed the current voucher payable");
        }
        if (request.paidAt().isAfter(Instant.now().plusSeconds(300))) {
            throw new BizException("VOUCHER_SETTLEMENT_PAYMENT_TIME_INVALID", "Offline payment time cannot be in the future");
        }
        UUID paymentId = UUID.randomUUID();
        try {
            settlements.insertPayment(paymentId, operationId, item.batchId(), item.originItemId(), request.amount(),
                    request.paymentReference().trim(), actor, request.paidAt(), request.comment().trim());
            settlements.audit(operationId, requestHash, actor, "VOUCHER_SETTLEMENT_PAYMENT_RECORDED",
                    "VOUCHER_SETTLEMENT_ITEM", itemId.toString(), request.comment().trim());
        } catch (DuplicateKeyException conflict) {
            VoucherSettlementMapper.Operation retried = settlements.findOperation(operationId);
            if (retried == null) throw conflict;
            requireSameOperation(retried, requestHash, "VOUCHER_SETTLEMENT_PAYMENT_RECORDED",
                    "VOUCHER_SETTLEMENT_ITEM", itemId.toString());
            VoucherSettlementPaymentVO repeatedPayment = settlements.paymentByOperation(operationId);
            if (repeatedPayment == null) throw conflict;
            return repeatedPayment;
        }
        settlements.refreshStatus(item.batchId());
        return settlements.payments(item.batchId()).stream()
                .filter(payment -> payment.paymentId().equals(paymentId)).findFirst()
                .orElseThrow(() -> new BizException("VOUCHER_SETTLEMENT_PAYMENT_NOT_FOUND",
                        "Payment proof could not be loaded after recording"));
    }

    private void persist(CreateVoucherSettlementBatchDTO request, String actor, String requestHash,
            VoucherSettlementBatchVO previous, int revision, UUID batchId,
            VoucherRedemptionSnapshotReader.SourceRead source) {
        Map<TerminalKey, Totals> grouped = new TreeMap<>();
        BigDecimal purchaseTotal = BigDecimal.ZERO;
        BigDecimal voucherTotal = BigDecimal.ZERO;
        BigDecimal accountTotal = BigDecimal.ZERO;
        List<VoucherRedemptionSnapshotVO> ordered = source.items().stream()
                .sorted(Comparator.comparing(VoucherRedemptionSnapshotVO::redemptionId)).toList();
        for (VoucherRedemptionSnapshotVO redemption : ordered) {
            if (!"CNY".equals(redemption.currency())) {
                throw new BizException("VOUCHER_SETTLEMENT_CURRENCY_UNSUPPORTED",
                        "Voucher settlement source contains an unsupported currency");
            }
            TerminalKey key = new TerminalKey(redemption.tenantId(), redemption.terminalId());
            Totals totals = grouped.computeIfAbsent(key, ignored -> new Totals());
            totals.add(redemption);
            purchaseTotal = purchaseTotal.add(new BigDecimal(redemption.purchaseAmount()));
            voucherTotal = voucherTotal.add(new BigDecimal(redemption.voucherAmount()));
            accountTotal = accountTotal.add(new BigDecimal(redemption.accountAmount()));
        }
        String sourceHash = sourceHash(ordered);
        Map<TerminalKey, VoucherSettlementMapper.HistoricalTerminal> priorItems = new TreeMap<>();
        if (previous != null) {
            for (VoucherSettlementMapper.HistoricalTerminal prior : settlements.historicalTerminals(previous.batchId())) {
                priorItems.put(new TerminalKey(prior.tenantId(), prior.terminalId()), prior);
            }
        }
        settlements.insertBatch(batchId, request.operationId().toString(), request.businessDay(), revision,
                request.supersedesBatchId(), source.snapshotAt(), ordered.size(), sourceHash,
                purchaseTotal, voucherTotal, accountTotal, actor,
                request.recheckReason() == null ? null : request.recheckReason().trim());
        for (Map.Entry<TerminalKey, Totals> entry : grouped.entrySet()) {
            TerminalKey key = entry.getKey();
            VoucherSettlementMapper.HistoricalTerminal prior = priorItems.get(key);
            VoucherSettlementMapper.MerchantTerminal current = settlements.merchantTerminal(key.tenantId(), key.terminalId());
            if (prior == null && (current == null || !current.active())) {
                throw new BizException("VOUCHER_SETTLEMENT_MERCHANT_MAPPING_REQUIRED",
                        "Every redeemed terminal must have an active merchant and window mapping before settlement");
            }
            UUID newItemId = UUID.randomUUID();
            UUID originItemId = prior == null ? newItemId : prior.originItemId();
            Totals totals = entry.getValue();
            String merchantId = prior == null ? current.merchantId() : prior.merchantId();
            String windowName = prior == null ? current.windowName() : prior.windowName();
            settlements.insertItem(newItemId, originItemId, batchId, merchantId, key.tenantId(),
                    key.terminalId(), windowName, totals.count, totals.purchase, totals.voucher, totals.account);
        }
        for (Map.Entry<TerminalKey, VoucherSettlementMapper.HistoricalTerminal> entry : priorItems.entrySet()) {
            if (grouped.containsKey(entry.getKey())) continue;
            VoucherSettlementMapper.HistoricalTerminal prior = entry.getValue();
            settlements.insertItem(UUID.randomUUID(), prior.originItemId(), batchId, prior.merchantId(),
                    prior.tenantId(), prior.terminalId(), prior.windowName(), 0,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        settlements.refreshStatus(batchId);
        settlements.audit(request.operationId().toString(), requestHash, actor, "VOUCHER_SETTLEMENT_CREATED",
                "VOUCHER_SETTLEMENT", batchId.toString(), request.recheckReason() == null
                        ? "Settlement batch generated" : request.recheckReason().trim());
    }

    private VoucherSettlementBatchVO requireBatch(UUID batchId) {
        VoucherSettlementBatchVO batch = settlements.batch(batchId);
        if (batch == null) throw new BizException("VOUCHER_SETTLEMENT_NOT_FOUND", "Settlement batch was not found");
        return batch;
    }

    private static String sourceHash(List<VoucherRedemptionSnapshotVO> items) {
        StringBuilder canonical = new StringBuilder();
        for (VoucherRedemptionSnapshotVO item : items) {
            canonical.append(item.redemptionId()).append('|').append(item.operationId()).append('|')
                    .append(item.accountId()).append('|').append(item.tenantId()).append('|')
                    .append(item.terminalId()).append('|').append(item.occurredAt()).append('|')
                    .append(item.purchaseAmount()).append('|').append(item.voucherAmount()).append('|')
                    .append(item.accountAmount()).append('|').append(item.currency()).append('\n');
        }
        return hash(canonical.toString());
    }

    private static String hash(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(String.join("\u0000", values)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void requireSameOperation(VoucherSettlementMapper.Operation operation, String requestHash,
            String action, String entityType, String entityId) {
        if (!operation.requestHash().equals(requestHash) || !operation.action().equals(action)
                || !operation.entityType().equals(entityType) || !operation.entityId().equals(entityId)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Clearing operation ID was used for another request");
        }
    }

    private record TerminalKey(String tenantId, String terminalId) implements Comparable<TerminalKey> {
        @Override
        public int compareTo(TerminalKey other) {
            int tenant = tenantId.compareTo(other.tenantId);
            return tenant != 0 ? tenant : terminalId.compareTo(other.terminalId);
        }
    }

    private static final class Totals {
        private int count;
        private BigDecimal purchase = BigDecimal.ZERO;
        private BigDecimal voucher = BigDecimal.ZERO;
        private BigDecimal account = BigDecimal.ZERO;

        private void add(VoucherRedemptionSnapshotVO redemption) {
            count++;
            purchase = purchase.add(new BigDecimal(redemption.purchaseAmount()));
            voucher = voucher.add(new BigDecimal(redemption.voucherAmount()));
            account = account.add(new BigDecimal(redemption.accountAmount()));
        }
    }
}
