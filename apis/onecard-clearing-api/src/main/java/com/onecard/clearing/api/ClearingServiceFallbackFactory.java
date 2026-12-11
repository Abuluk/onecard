package com.onecard.clearing.api;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.common.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;

public class ClearingServiceFallbackFactory implements FallbackFactory<ClearingServiceClient> {
    private static final Logger LOG = LoggerFactory.getLogger(ClearingServiceFallbackFactory.class);

    @Override
    public ClearingServiceClient create(Throwable cause) {
        LOG.warn("Clearing service fallback exceptionType={}", cause.getClass().getName(),
                new RuntimeException("Clearing service call failed", cause));
        return request -> Result.failure("CLEARING_UNAVAILABLE", "Clearing service is unavailable");
    }
}
