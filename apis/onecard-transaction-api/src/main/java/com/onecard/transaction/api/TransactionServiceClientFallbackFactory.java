package com.onecard.transaction.api;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.api.dto.TransactionDebitDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCreditVO;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotPageVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import feign.FeignException;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class TransactionServiceClientFallbackFactory implements FallbackFactory<TransactionServiceClient> {
    private static final Logger LOG = LoggerFactory.getLogger(TransactionServiceClientFallbackFactory.class);

    @Override
    public TransactionServiceClient create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Transaction service call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Transaction service fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return new TransactionServiceClient() {
            @Override
            public Result<TransactionDebitVO> submitDebit(TransactionDebitDTO request) {
                return unavailable();
            }

            @Override
            public Result<TransactionDebitVO> getDebit(String operationId) {
                return cause instanceof FeignException.NotFound
                        ? Result.failure("NOT_FOUND", "Transaction operation was not found")
                        : unavailable();
            }

            @Override
            public Result<TransactionDebitVO> submitDeviceConsumption(TransactionDeviceConsumptionDTO request) {
                return unavailable();
            }

            @Override
            public Result<TransactionCreditVO> submitCredit(TransactionCreditDTO request) {
                return unavailable();
            }

            @Override
            public Result<TransactionCreditVO> recordCreditOutcome(String operationId, TransactionCreditOutcomeDTO request) {
                return unavailable();
            }

            @Override
            public Result<TransactionCreditVO> getCredit(String operationId) {
                return unavailable();
            }

            @Override
            public Result<TransactionReconciliationSnapshotPageVO> findReconciliationSnapshots(
                    TransactionReconciliationQuery query) {
                return unavailable();
            }

            @Override
            public Result<VoucherRedemptionSnapshotPageVO> findVoucherRedemptionSnapshots(
                    VoucherRedemptionSnapshotQuery query) {
                return unavailable();
            }

            private <T> Result<T> unavailable() {
                return Result.failure("TRANSACTION_UNAVAILABLE", "Transaction service is unavailable; result remains unresolved");
            }
        };
    }
}
