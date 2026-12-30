package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentRefundDTO;
import com.onecard.payment.dto.AdminCreatePaymentRefundDTO;
import com.onecard.payment.dto.AdminPaymentRefundQuery;
import com.onecard.payment.dto.AdminRefundablePaymentQuery;
import com.onecard.payment.mapper.PaymentAdminAuditMapper;
import com.onecard.payment.mapper.PaymentAdminMapper;
import com.onecard.payment.vo.AdminPaymentRefundPageVO;
import com.onecard.payment.vo.AdminPaymentRefundVO;
import com.onecard.payment.vo.AdminPaymentSummaryVO;
import com.onecard.payment.vo.AdminRefundablePaymentPageVO;
import com.onecard.payment.vo.PaymentAdminAuditPageVO;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class PaymentAdminService {
    private final PaymentAdminMapper mapper;
    private final PaymentAdminAuditMapper audit;
    private final PaymentRefundService refunds;
    private final Clock clock = Clock.systemUTC();

    public PaymentAdminService(PaymentAdminMapper mapper, PaymentAdminAuditMapper audit,
            PaymentRefundService refunds) {
        this.mapper = mapper;
        this.audit = audit;
        this.refunds = refunds;
    }

    public AdminPaymentRefundPageVO listRefunds(AdminPaymentRefundQuery query) {
        return new AdminPaymentRefundPageVO(mapper.findRefunds(query), query.page(), query.size(),
                mapper.countRefunds(query.status()));
    }

    public AdminRefundablePaymentPageVO listRefundablePayments(AdminRefundablePaymentQuery query) {
        return new AdminRefundablePaymentPageVO(mapper.findRefundablePayments(query), query.page(), query.size(),
                mapper.countRefundablePayments(query.search()));
    }

    public AdminPaymentRefundVO createRefund(AdminCreatePaymentRefundDTO request, String actor) {
        return createRefund(request, actor, false);
    }

    public AdminPaymentRefundVO createClosureRefund(AdminCreatePaymentRefundDTO request, String actor) {
        return createRefund(request, actor, true);
    }

    public com.onecard.payment.vo.AdminClosureRefundQuoteVO closureRefundQuote(UUID paymentId) {
        return refunds.closureQuote(paymentId);
    }

    private AdminPaymentRefundVO createRefund(AdminCreatePaymentRefundDTO request, String actor, boolean closureRefund) {
        UUID refundId = UUID.nameUUIDFromBytes((request.paymentId() + ":" + request.refundRequestNo())
                .getBytes(StandardCharsets.UTF_8));
        PaymentRefundDTO command = new PaymentRefundDTO(refundId, request.paymentId(), request.refundRequestNo(),
                request.amount(), request.currency(), request.reason());
        if (closureRefund) refunds.createClosureRefund(command, actor);
        else refunds.create(command, actor);
        return requireRefund(refundId);
    }

    public AdminPaymentRefundVO refreshRefund(UUID refundId, String actor) {
        var before = refunds.get(refundId);
        var after = refunds.recoverProviderRefund(before);
        audit.record(after.refundRequestNo(), actor, "PAYMENT_REFUND_STATUS_REFRESHED", "PAYMENT_REFUND",
                refundId.toString(), after.reason(), after.refundStatus().name(), clock.instant());
        return requireRefund(refundId);
    }

    public AdminPaymentSummaryVO summary() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Instant from = today.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant to = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return mapper.summary(from, to);
    }

    public PaymentAdminAuditPageVO audit(int page, int size) {
        long offset = (long) page * size;
        return new PaymentAdminAuditPageVO(audit.find(size, offset), page, size, audit.count());
    }

    private AdminPaymentRefundVO requireRefund(UUID refundId) {
        AdminPaymentRefundVO result = mapper.findRefund(refundId);
        if (result == null) throw new BizException("NOT_FOUND", "Refund was not found");
        return result;
    }
}
