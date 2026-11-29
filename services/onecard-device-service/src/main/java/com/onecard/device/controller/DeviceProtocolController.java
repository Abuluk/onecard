package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.security.DeviceMessageVerificationException;
import com.onecard.device.service.DeviceEventService;
import com.onecard.device.service.DeviceHeartbeatService;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import com.onecard.device.vo.DeviceHeartbeatReceiptVO;
import com.onecard.device.vo.DeviceEventReceiptStatus;
import com.onecard.device.vo.DeviceEventReceiptVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.json.JsonMapper;

import java.security.cert.X509Certificate;

@RestController
@RequestMapping("/api/device/v1/tenants/{tenantId}/devices/{terminalId}")
@Validated
public class DeviceProtocolController {

    private static final int MAX_BODY_BYTES = 256 * 1024;

    private final DeviceEventService eventService;
    private final DeviceHeartbeatService heartbeatService;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    public DeviceProtocolController(DeviceEventService eventService, DeviceHeartbeatService heartbeatService,
            JsonMapper jsonMapper, Validator validator) {
        this.eventService = eventService;
        this.heartbeatService = heartbeatService;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
    }

    @PostMapping("/events")
    public ResponseEntity<Result<DeviceEventReceiptVO>> submitEvent(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device event payload is too large");
        }
        SubmitDeviceEventDTO event = parseAndValidate(rawBody, SubmitDeviceEventDTO.class);
        X509Certificate certificate = requestCertificate(request);
        try {
            DeviceEventReceiptVO receipt = eventService.submit(tenantId, terminalId, event, rawBody, nonce,
                    signature, certificate);
            HttpStatus status = receipt.receiptStatus() == DeviceEventReceiptStatus.ACCEPTED
                    ? HttpStatus.ACCEPTED : HttpStatus.OK;
            return ResponseEntity.status(status).body(Result.success(receipt));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<Result<DeviceHeartbeatReceiptVO>> submitHeartbeat(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device heartbeat payload is too large");
        }
        DeviceHeartbeatDTO heartbeat = parseAndValidate(rawBody, DeviceHeartbeatDTO.class);
        X509Certificate certificate = requestCertificate(request);
        try {
            DeviceHeartbeatReceiptVO receipt = heartbeatService.submit(tenantId, terminalId, heartbeat, rawBody,
                    nonce, signature, certificate);
            HttpStatus status = receipt.receiptStatus() == DeviceHeartbeatReceiptStatus.ACCEPTED
                    ? HttpStatus.ACCEPTED : HttpStatus.OK;
            return ResponseEntity.status(status).body(Result.success(receipt));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    private <T> T parseAndValidate(byte[] rawBody, Class<T> requestType) {
        try {
            T value = jsonMapper.readValue(rawBody, requestType);
            var violations = validator.validate(value);
            if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
            return value;
        } catch (ConstraintViolationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BizException("VALIDATION_ERROR", "Request validation failed");
        }
    }

    private static X509Certificate requestCertificate(HttpServletRequest request) {
        Object attribute = request.getAttribute("jakarta.servlet.request.X509Certificate");
        if (!(attribute instanceof X509Certificate[] certificates) || certificates.length == 0) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device client certificate is required");
        }
        return certificates[0];
    }
}
