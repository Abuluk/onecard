package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.dto.DeviceAuditEventQuery;
import com.onecard.device.entity.DeviceAuditEventRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceAuditEventPageVO;
import com.onecard.device.vo.DeviceAuditEventVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;

@Service
public class DeviceAuditQueryService {

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 50;
    private static final Set<String> AUDIT_REASON_CODES = Set.of(
            "MAINTENANCE", "SECURITY_CONCERN", "DEVICE_REPORTED_LOST", "DECOMMISSIONED", "OTHER");

    private final DeviceAuditMapper auditMapper;
    private final DeviceRegistryMapper registryMapper;
    private final JsonMapper jsonMapper;

    public DeviceAuditQueryService(DeviceAuditMapper auditMapper, DeviceRegistryMapper registryMapper,
            JsonMapper jsonMapper) {
        this.auditMapper = auditMapper;
        this.registryMapper = registryMapper;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(readOnly = true)
    public DeviceAuditEventPageVO listForDevice(String tenantId, String terminalId, DeviceAuditEventQuery query) {
        if (registryMapper.find(tenantId, terminalId) == null) {
            throw new BizException("NOT_FOUND", "Device registry entry was not found");
        }
        int page = query.page() == null ? DEFAULT_PAGE : query.page();
        int size = query.size() == null ? DEFAULT_SIZE : query.size();
        long offset = (long) (page - 1) * size;
        long total = auditMapper.countForDevice(tenantId, terminalId, query.auditEventId(), query.traceId(),
                query.referenceId(), query.action(), query.outcome(), query.fromTime(), query.toTime());
        var events = auditMapper.listForDevice(tenantId, terminalId, query.auditEventId(), query.traceId(),
                query.referenceId(), query.action(), query.outcome(), query.fromTime(), query.toTime(), size, offset)
                .stream()
                .map(this::toVO)
                .toList();
        return new DeviceAuditEventPageVO(events, page, size, total);
    }

    private DeviceAuditEventVO toVO(DeviceAuditEventRecord event) {
        JsonNode details = auditDetails(event.details());
        String messageId = referenceValue(details, "messageId");
        String commandId = referenceValue(details, "commandId");
        String eventId = referenceValue(details, "eventId");
        String referenceType = null;
        String referenceId = null;
        if (messageId != null) {
            referenceType = "MESSAGE";
            referenceId = messageId;
        } else if (commandId != null) {
            referenceType = "COMMAND";
            referenceId = commandId;
        } else if (eventId != null) {
            referenceType = "EVENT";
            referenceId = eventId;
        }
        String reasonCode = details.path("reasonCode").asString();
        JsonNode localSeqNo = details.get("localSeqNo");
        return new DeviceAuditEventVO(event.auditEventId(), event.tenantId(), event.terminalId(),
                event.actorClientId(), event.action(), event.outcome(), event.traceId(), referenceType, referenceId,
                AUDIT_REASON_CODES.contains(reasonCode) ? reasonCode : null,
                localSeqNo != null && localSeqNo.isNumber() && localSeqNo.asLong() > 0
                        ? localSeqNo.asLong() : null,
                event.createdAt());
    }

    private static String referenceValue(JsonNode details, String field) {
        String value = details.path(field).asString();
        return value != null && value.matches("^[A-Za-z0-9._:-]{1,128}$") ? value : null;
    }

    private JsonNode auditDetails(String detailsJson) {
        try {
            JsonNode details = jsonMapper.readTree(detailsJson);
            return details != null && details.isObject() ? details : jsonMapper.createObjectNode();
        } catch (Exception exception) {
            return jsonMapper.createObjectNode();
        }
    }
}
