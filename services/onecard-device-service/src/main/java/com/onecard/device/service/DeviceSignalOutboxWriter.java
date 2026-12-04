package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceCommandAvailableEvent;
import com.onecard.device.api.dto.DeviceStateChangedEvent;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.entity.DeviceOutboxType;
import com.onecard.device.mapper.DeviceOutboxMapper;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DeviceSignalOutboxWriter {

    private final DeviceOutboxMapper outboxMapper;
    private final JsonMapper jsonMapper;

    public DeviceSignalOutboxWriter(DeviceOutboxMapper outboxMapper, JsonMapper jsonMapper) {
        this.outboxMapper = outboxMapper;
        this.jsonMapper = jsonMapper;
    }

    public void commandCreated(DeviceCommandRecord command, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        DeviceCommandAvailableEvent event = new DeviceCommandAvailableEvent(eventId, command.commandId(),
                command.tenantId(), command.terminalId(), command.commandId(), command.commandVersion(),
                command.expectedShadowVersion(), command.expiresAt(), command.payloadDigest(), occurredAt, 1);
        insert(eventId, command.tenantId(), command.terminalId(), command.commandId(), command.commandVersion(),
                DeviceOutboxType.DEVICE_COMMAND, event, occurredAt);
    }

    public void stateChanged(String tenantId, String terminalId, DeviceStateSignalType signalType, long stateVersion,
            String stateDigest, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        DeviceStateChangedEvent event = new DeviceStateChangedEvent(eventId, messageId, tenantId, terminalId,
                signalType, stateVersion, stateDigest, occurredAt, 1);
        insert(eventId, tenantId, terminalId, messageId, stateVersion, DeviceOutboxType.DEVICE_STATE, event,
                occurredAt);
    }

    public void connectionsOffline(List<DeviceConnectionRecord> connections, Instant occurredAt) {
        List<DeviceOutboxEvent> events = connections.stream().map(connection -> {
            UUID eventId = UUID.randomUUID();
            UUID messageId = UUID.randomUUID();
            DeviceStateChangedEvent event = new DeviceStateChangedEvent(eventId, messageId,
                    connection.tenantId(), connection.terminalId(), DeviceStateSignalType.CONNECTION_OFFLINE,
                    connection.lastLocalSeqNo(), null, occurredAt, 1);
            return event(eventId, connection.tenantId(), connection.terminalId(), messageId,
                    connection.lastLocalSeqNo(), DeviceOutboxType.DEVICE_STATE, event, occurredAt);
        }).toList();
        outboxMapper.insertAll(events, occurredAt);
    }

    private void insert(UUID eventId, String tenantId, String terminalId, UUID messageId, long localSeqNo,
            DeviceOutboxType type, Object payload, Instant occurredAt) {
        outboxMapper.insert(event(eventId, tenantId, terminalId, messageId, localSeqNo, type, payload, occurredAt),
                occurredAt);
    }

    private DeviceOutboxEvent event(UUID eventId, String tenantId, String terminalId, UUID messageId,
            long localSeqNo, DeviceOutboxType type, Object payload, Instant occurredAt) {
        try {
            String payloadJson = jsonMapper.writeValueAsString(payload);
            return new DeviceOutboxEvent(eventId, tenantId, terminalId, messageId, localSeqNo, type, 1,
                    payloadJson, occurredAt);
        } catch (Exception exception) {
            throw new IllegalStateException("Device state signal could not be serialized", exception);
        }
    }
}
