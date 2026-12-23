package com.onecard.access.api;

import com.onecard.access.api.dto.DeviceAccessEventReceiptVO;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceEventDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "onecard-access-service",
        url = "${DEVICE_ACCESS_SERVICE_URL:http://onecard-access-service:8088}", contextId = "accessDeviceEventApi",
        path = "/api/access/internal/v1/tenants", fallbackFactory = AccessDeviceEventFallbackFactory.class)
public interface AccessDeviceEventApi {

    @PostMapping("/{tenantId}/device-events")
    Result<DeviceAccessEventReceiptVO> ingestDeviceAccessEvent(@PathVariable("tenantId") String tenantId,
            @RequestHeader("X-OneCard-Access-Event-Timestamp") String timestamp,
            @RequestHeader("X-OneCard-Access-Event-Digest") String bodyDigest,
            @RequestHeader("X-OneCard-Access-Event-Signature") String signature,
            @RequestBody DeviceEventDTO event);
}
