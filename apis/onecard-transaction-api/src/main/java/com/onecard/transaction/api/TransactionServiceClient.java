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
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "onecard-transaction-service", path = "/api/transactions/internal/v1",
        fallbackFactory = TransactionServiceClientFallbackFactory.class)
public interface TransactionServiceClient {
    @PostMapping("/debits")
    Result<TransactionDebitVO> submitDebit(@Valid @RequestBody TransactionDebitDTO request);

    @GetMapping("/debits/{operationId}")
    Result<TransactionDebitVO> getDebit(@PathVariable String operationId);

    @PostMapping("/device-consumptions")
    Result<TransactionDebitVO> submitDeviceConsumption(@Valid @RequestBody TransactionDeviceConsumptionDTO request);

    @PostMapping("/credits")
    Result<TransactionCreditVO> submitCredit(@Valid @RequestBody TransactionCreditDTO request);

    @PostMapping("/credits/{operationId}/outcome")
    Result<TransactionCreditVO> recordCreditOutcome(@PathVariable String operationId,
            @Valid @RequestBody TransactionCreditOutcomeDTO request);

    @GetMapping("/credits/{operationId}")
    Result<TransactionCreditVO> getCredit(@PathVariable String operationId);

    @GetMapping("/reconciliation/snapshots")
    Result<TransactionReconciliationSnapshotPageVO> findReconciliationSnapshots(
            @Valid @SpringQueryMap TransactionReconciliationQuery query);

    @GetMapping("/reconciliation/voucher-redemptions")
    Result<VoucherRedemptionSnapshotPageVO> findVoucherRedemptionSnapshots(
            @Valid @SpringQueryMap VoucherRedemptionSnapshotQuery query);
}
