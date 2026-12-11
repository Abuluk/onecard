package com.onecard.clearing.api;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "onecard-clearing-service", path = "/api/clearing/internal/v1",
        fallbackFactory = ClearingServiceFallbackFactory.class)
public interface ClearingServiceClient {
    @PostMapping("/reconciliation/imports")
    Result<ReconciliationImportVO> registerImport(@Valid @RequestBody ReconciliationImportDTO request);
}
