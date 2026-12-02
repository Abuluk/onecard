package com.onecard.transaction.service;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class DeviceConsumptionEventHandler {

    private static final int MAX_EVENT_BYTES = 256 * 1024;

    private final JsonMapper jsonMapper;
    private final DeviceConsumptionInboxMapper inboxMapper;
    private final TransactionDebitService transactionService;

    public DeviceConsumptionEventHandler(JsonMapper jsonMapper, DeviceConsumptionInboxMapper inboxMapper,
            TransactionDebitService transactionService) {
        this.jsonMapper = jsonMapper;
        this.inboxMapper = inboxMapper;
        this.transactionService = transactionService;
    }

    public HandleResult handle(byte[] body) {
        DeviceEventDTO event = validate(body);
        JsonNode payload = event.payload();
        UUID accountId = uuid(payload, "accountId");
        UUID cardId = uuid(payload, "cardId");
        String amount = text(payload, "amount");
        CurrencyCode currency = currency(payload, "currency");
        String sourceRef = payload.path("sourceRef").asText(event.messageId().toString());
        String operationId = event.tenantId() + ":" + event.terminalId() + ":" + event.messageId();
        DeviceConsumptionInboxMapper.Claim claim = inboxMapper.claim(event.messageId().toString(), event.tenantId(),
                event.terminalId(), event.localSeqNo(), event.payloadDigest(), operationId, Instant.now());
        if (claim == DeviceConsumptionInboxMapper.Claim.DUPLICATE) return HandleResult.DUPLICATE;
        if (claim == DeviceConsumptionInboxMapper.Claim.CONFLICT) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption message conflicts with stored data");
        }
        try {
            transactionService.submit(new DebitFundsDTO(operationId, accountId, cardId, amount, currency,
                    "DEVICE_CONSUMPTION", sourceRef));
            inboxMapper.processed(event.messageId().toString(), Instant.now());
            return HandleResult.PROCESSED;
        } catch (RuntimeException exception) {
            inboxMapper.failed(event.messageId().toString(), exception.getClass().getSimpleName(), Instant.now());
            throw exception;
        }
    }

    public DeviceEventDTO validate(byte[] body) {
        if (body != null && body.length > MAX_EVENT_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device consumption event exceeds 256 KiB");
        }
        DeviceEventDTO event = parse(body);
        if (event == null || event.eventType() != DeviceEventType.CONSUMPTION) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption consumer received another event type");
        }
        if (event.schemaVersion() != 1 || event.messageId() == null || event.tenantId() == null
                || event.tenantId().isBlank() || event.terminalId() == null || event.terminalId().isBlank()
                || event.localSeqNo() < 1 || event.issuedAt() == null || event.occurredAt() == null) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption event identity is invalid");
        }
        String digest = sha256(canonical(event.payload()));
        if (!digest.equals(event.payloadDigest())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device event payload digest is invalid");
        }
        JsonNode payload = event.payload();
        uuid(payload, "accountId");
        uuid(payload, "cardId");
        text(payload, "amount");
        currency(payload, "currency");
        return event;
    }

    private DeviceEventDTO parse(byte[] body) {
        try {
            return jsonMapper.readValue(body, DeviceEventDTO.class);
        } catch (Exception exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption event is invalid");
        }
    }

    private String canonical(JsonNode value) {
        if (value == null || !value.isObject()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption payload must be an object");
        }
        return jsonMapper.writeValueAsString(value);
    }

    private static UUID uuid(JsonNode payload, String field) {
        try {
            return UUID.fromString(text(payload, field));
        } catch (IllegalArgumentException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption payload field is invalid: " + field);
        }
    }

    private static String text(JsonNode payload, String field) {
        String value = payload.path(field).asText(null);
        if (value == null || value.isBlank()) throw new BizException("DEVICE_EVENT_CONFLICT",
                "Consumption payload field is missing: " + field);
        return value;
    }

    private static CurrencyCode currency(JsonNode payload, String field) {
        try {
            return CurrencyCode.valueOf(text(payload, field));
        } catch (IllegalArgumentException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption currency is invalid");
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public enum HandleResult {
        PROCESSED,
        DUPLICATE
    }
}
