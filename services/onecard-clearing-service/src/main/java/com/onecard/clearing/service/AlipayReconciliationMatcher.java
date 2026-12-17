package com.onecard.clearing.service;

import com.onecard.clearing.entity.AlipayTradeBillRow;
import com.onecard.clearing.entity.ReconciliationMatch;
import com.onecard.payment.api.dto.PaymentReconciliationRefundVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class AlipayReconciliationMatcher {
    public List<ReconciliationMatch> match(UUID importId, List<AlipayTradeBillRow> rows,
            List<PaymentReconciliationSnapshotVO> payments, Instant from, Instant to) {
        Map<String, PaymentReconciliationSnapshotVO> paymentsByOrder = new HashMap<>();
        Map<String, RefundReference> refundsByRequest = new HashMap<>();
        for (PaymentReconciliationSnapshotVO payment : payments) {
            Instant paymentAt = payment.paymentCompletedAt();
            boolean paymentInRange = paymentAt != null && !paymentAt.isBefore(from) && paymentAt.isBefore(to);
            if (paymentInRange) paymentsByOrder.put(payment.merchantOrderNo(), payment);
            for (PaymentReconciliationRefundVO refund : payment.refunds()) {
                refundsByRequest.put(refundKey(payment.merchantOrderNo(), refund.refundRequestNo()),
                        new RefundReference(payment, refund));
            }
        }

        List<ReconciliationMatch> result = new ArrayList<>();
        Set<String> seenProviderEntries = new HashSet<>();
        Set<String> observedPayments = new HashSet<>();
        Set<String> observedRefunds = new HashSet<>();
        int recordIndex = 0;
        for (AlipayTradeBillRow row : rows) {
            recordIndex++;
            String key = row.businessType() + "|" + row.merchantOrderNo() + "|" + row.refundRequestNo();
            if (!seenProviderEntries.add(key)) {
                result.add(match(recordIndex, row, "DIFFERENCE", "DUPLICATE_PROVIDER_ENTRY", null, null, null));
            } else if (("交易".equals(row.businessType()) || "退款".equals(row.businessType()))
                    && !providerTimeInRange(row.completedAt(), from, to)) {
                result.add(match(recordIndex, row, "DIFFERENCE",
                        row.completedAt() == null ? "PROVIDER_COMPLETION_TIME_MISSING" : "PROVIDER_DATE_MISMATCH",
                        null, null, null));
            } else if ("交易".equals(row.businessType())) {
                PaymentReconciliationSnapshotVO payment = paymentsByOrder.get(row.merchantOrderNo());
                result.add(match(recordIndex, row, paymentDifference(row, payment),
                        paymentDifferenceCode(row, payment), payment == null ? null : payment.paymentId(), null,
                        payment == null ? null : payment.operationId()));
                observedPayments.add(row.merchantOrderNo());
            } else if ("退款".equals(row.businessType())) {
                RefundReference refund = refundsByRequest.get(refundKey(row.merchantOrderNo(), row.refundRequestNo()));
                result.add(match(recordIndex, row, refundDifference(row, refund, from, to),
                        refundDifferenceCode(row, refund, from, to),
                        refund == null ? null : refund.payment().paymentId(),
                        refund == null ? null : refund.refund().refundId(),
                        refund == null ? null : refund.refund().accountReversalOperationId()));
                observedRefunds.add(refundKey(row.merchantOrderNo(), row.refundRequestNo()));
            } else {
                result.add(match(recordIndex, row, "DIFFERENCE", "UNSUPPORTED_BUSINESS_TYPE", null, null, null));
            }
        }

        for (PaymentReconciliationSnapshotVO payment : payments) {
            if (payment.paymentCompletedAt() != null && !payment.paymentCompletedAt().isBefore(from)
                    && payment.paymentCompletedAt().isBefore(to) && payment.platformStatus().name().equals("SUCCEEDED")
                    && !observedPayments.contains(payment.merchantOrderNo())) {
                recordIndex++;
                result.add(new ReconciliationMatch(recordIndex, null, "交易", payment.merchantOrderNo(),
                        payment.channelOrderNo(), null, new BigDecimal(payment.amount()), null,
                        "DIFFERENCE", "MISSING_PROVIDER_ENTRY", payment.paymentId(), null,
                        payment.operationId()));
            }
            for (PaymentReconciliationRefundVO refund : payment.refunds()) {
                if (inside(refund.updatedAt(), from, to)
                        && !observedRefunds.contains(refundKey(payment.merchantOrderNo(), refund.refundRequestNo()))) {
                    recordIndex++;
                    result.add(new ReconciliationMatch(recordIndex, null, "退款", payment.merchantOrderNo(),
                            payment.channelOrderNo(), refund.refundRequestNo(), new BigDecimal(refund.amount()),
                            null, "DIFFERENCE", "MISSING_PROVIDER_ENTRY", payment.paymentId(), refund.refundId(),
                            refund.accountReversalOperationId()));
                }
            }
        }
        return List.copyOf(result);
    }

    private static String paymentDifference(AlipayTradeBillRow row, PaymentReconciliationSnapshotVO payment) {
        return paymentDifferenceCode(row, payment) == null ? "MATCHED" : "DIFFERENCE";
    }

    private static String paymentDifferenceCode(AlipayTradeBillRow row, PaymentReconciliationSnapshotVO payment) {
        if (payment == null) return "UNMATCHED_PROVIDER_ENTRY";
        if (!sameProviderTrade(row.providerTradeNo(), payment.channelOrderNo())) return "PROVIDER_TRADE_NO_MISMATCH";
        if (row.orderAmount() == null || row.orderAmount().compareTo(new BigDecimal(payment.amount())) != 0) {
            return "AMOUNT_MISMATCH";
        }
        if (!payment.platformStatus().name().equals("SUCCEEDED") || !payment.accountStatus().name().equals("POSTED")
                || payment.accountJournalId() == null) return "PAYMENT_STATE_MISMATCH";
        return null;
    }

    private static String refundDifference(AlipayTradeBillRow row, RefundReference reference, Instant from, Instant to) {
        return refundDifferenceCode(row, reference, from, to) == null ? "MATCHED" : "DIFFERENCE";
    }

    private static String refundDifferenceCode(AlipayTradeBillRow row, RefundReference reference,
            Instant from, Instant to) {
        if (row.refundRequestNo() == null || row.refundRequestNo().isBlank()) return "REFUND_REQUEST_NO_MISSING";
        if (reference == null) return "UNMATCHED_PROVIDER_REFUND";
        PaymentReconciliationSnapshotVO payment = reference.payment();
        PaymentReconciliationRefundVO refund = reference.refund();
        if (!sameProviderTrade(row.providerTradeNo(), payment.channelOrderNo())) return "PROVIDER_TRADE_NO_MISMATCH";
        if (row.orderAmount() == null
                || row.orderAmount().abs().compareTo(new BigDecimal(refund.amount())) != 0) return "AMOUNT_MISMATCH";
        if (!inside(refund.updatedAt(), from, to)) return "REFUND_DATE_MISMATCH";
        if (!refund.refundStatus().name().equals("REVERSED") || !refund.accountStatus().name().equals("POSTED")) {
            return "REFUND_STATE_MISMATCH";
        }
        return null;
    }

    private static boolean sameProviderTrade(String actual, String expected) {
        return actual != null && !actual.isBlank() && expected != null && !expected.isBlank()
                && actual.equals(expected);
    }

    private static String refundKey(String merchantOrderNo, String refundRequestNo) {
        return merchantOrderNo + "|" + refundRequestNo;
    }

    private static boolean inside(Instant value, Instant from, Instant to) {
        return value != null && !value.isBefore(from) && value.isBefore(to);
    }

    private static boolean providerTimeInRange(LocalDateTime completedAt, Instant from, Instant to) {
        return completedAt != null && inside(completedAt.atZone(ClearingBusinessDay.ZONE).toInstant(), from, to);
    }

    private static ReconciliationMatch match(int recordIndex, AlipayTradeBillRow row, String status,
            String code, UUID paymentId, UUID refundId, String accountOperationId) {
        return new ReconciliationMatch(recordIndex, row.lineNumber(), row.businessType(), row.merchantOrderNo(),
                row.providerTradeNo(), row.refundRequestNo(), row.orderAmount(), row.serviceFee(), status,
                code, paymentId, refundId, accountOperationId);
    }

    private record RefundReference(PaymentReconciliationSnapshotVO payment, PaymentReconciliationRefundVO refund) {
    }
}
