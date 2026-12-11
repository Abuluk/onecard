package com.onecard.payment.service;

import com.onecard.payment.mapper.PaymentRefundMapper;
import java.util.UUID;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class PaymentRefundRecoveryService {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentRefundRecoveryService.class);
    private final PaymentRefundMapper mapper;
    private final PaymentRefundService refunds;
    private final Clock clock;

    public PaymentRefundRecoveryService(PaymentRefundMapper mapper, PaymentRefundService refunds, Clock clock) {
        this.mapper = mapper;
        this.refunds = refunds;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.payment.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        var staleSubmissionBefore = clock.instant().minusSeconds(30).truncatedTo(ChronoUnit.MICROS);
        for (var refund : mapper.nextForProvider(staleSubmissionBefore, 128)) {
            try {
                refunds.recoverProviderRefund(refund);
            } catch (RuntimeException failure) {
                LOG.warn("payment_refund_recovery_failed refundId={} exceptionType={}", refund.refundId(),
                        failure.getClass().getName());
            }
        }
    }
}
