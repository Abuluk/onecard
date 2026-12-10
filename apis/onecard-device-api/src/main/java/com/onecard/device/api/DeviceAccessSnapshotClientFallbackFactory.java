package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DeviceAccessSnapshotClientFallbackFactory implements FallbackFactory<DeviceAccessSnapshotApi> {

    private static final Logger LOG = LoggerFactory.getLogger(DeviceAccessSnapshotClientFallbackFactory.class);

    @Override
    public DeviceAccessSnapshotApi create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Device access snapshot command call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Device access snapshot fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return new DeviceAccessSnapshotApi() {
            @Override
            public Result<AccessSnapshotCommandVO> createAccessSnapshotCommand(String tenantId, String terminalId,
                    String idempotencyKey, AccessSnapshotCommandCreateDTO request) {
                return Result.failure("DEVICE_UNAVAILABLE",
                        "Device snapshot command is unavailable; the snapshot remains pending");
            }

            @Override
            public Result<AccessSnapshotCommandVO> getAccessSnapshotCommand(String tenantId, String terminalId,
                    UUID commandId) {
                return Result.failure("DEVICE_UNAVAILABLE",
                        "Device snapshot command status is unavailable; delivery remains unresolved");
            }
        };
    }
}
