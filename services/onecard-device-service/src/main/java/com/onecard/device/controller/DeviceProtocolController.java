package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.DeviceActivationDTO;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.dto.DeviceReservationReconciliationDTO;
import com.onecard.device.dto.AcknowledgeDeviceCommandDTO;
import com.onecard.device.dto.PollDeviceCommandsDTO;
import com.onecard.device.dto.DeviceShadowReportDTO;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.security.DeviceMessageVerificationException;
import com.onecard.device.service.DeviceCommandAckOutcome;
import com.onecard.device.adapter.DeviceProtocolAdapter;
import com.onecard.device.vo.DeviceActivationVO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceReservationReconciliationVO;
import com.onecard.device.vo.DeviceCommandAckVO;
import com.onecard.device.vo.DeviceCommandBatchVO;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import com.onecard.device.vo.DeviceHeartbeatReceiptVO;
import com.onecard.device.vo.DeviceEventReceiptStatus;
import com.onecard.device.vo.DeviceEventReceiptVO;
import com.onecard.device.vo.DeviceShadowReportReceiptStatus;
import com.onecard.device.vo.DeviceShadowReportReceiptVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.json.JsonMapper;

import java.security.cert.X509Certificate;
import java.util.UUID;

@RestController
@Tag(
        name = "终端设备协议",
        description = "终端和控制器的设备身份协议入口。除激活外，请求按设备证书/签名、时间戳及 nonce 校验。设备消息接收回执仅代表服务端已受理，业务结果需使用状态查询确认。")
@RequestMapping("/api/device/v1/tenants/{tenantId}/devices/{terminalId}")
@Validated
public class DeviceProtocolController {

    private static final int MAX_BODY_BYTES = 256 * 1024;

    private final DeviceProtocolAdapter protocolAdapter;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    public DeviceProtocolController(DeviceProtocolAdapter protocolAdapter, JsonMapper jsonMapper, Validator validator) {
        this.protocolAdapter = protocolAdapter;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
    }

    @PostMapping("/activation")
    @Operation(
            summary = "激活已登记设备",
            description = "用途：校验设备激活证明并建立设备身份凭据。使用：设备登记后提交 DeviceActivationDTO 原始请求体，并提供 X-Device-Nonce、X-Device-Signature 及登记所需客户端证书。激活成功后保存服务端签发的设备凭据。")
    public Result<DeviceActivationVO> activateDevice(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device activation proof is too large");
        }
        DeviceActivationDTO activation = parseAndValidate(rawBody, DeviceActivationDTO.class);
        try {
            return Result.success(protocolAdapter.activate(tenantId, terminalId, activation, rawBody, nonce,
                    signature, requestCertificate(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @GetMapping("/commands")
    @Operation(
            summary = "拉取设备待处理命令",
            description = "用途：设备按命令版本游标拉取服务端已排队命令。使用：传 afterVersion 和 limit，limit 最大为 100，并对请求签名。设备执行命令后必须调用确认接口。")
    public Result<DeviceCommandBatchVO> pollCommands(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestParam(defaultValue = "0") long afterVersion,
            @RequestParam(defaultValue = "50") int limit,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @RequestBody(required = false) byte[] rawBody,
            HttpServletRequest request) {
        if (afterVersion < 0 || limit < 1 || limit > 100) {
            throw new BizException("VALIDATION_ERROR", "Command poll cursor or limit is invalid");
        }
        try {
            return Result.success(protocolAdapter.pollCommands(tenantId, terminalId, afterVersion, limit,
                    bodyOrEmpty(rawBody), nonce, signature, requestCertificate(request), requestPath(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/commands/poll")
    @Operation(
            summary = "批量认领待处理命令",
            description = "用途：通过请求体提交 afterVersion 和 limit 拉取并认领命令。使用：提交 PollDeviceCommandsDTO 原始报文并提供设备 nonce 和签名。与 GET 命令轮询采用对应协议方式，不应并行重复认领同一批次。")
    public Result<DeviceCommandBatchVO> claimCommands(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device command poll is too large");
        }
        PollDeviceCommandsDTO poll = parseAndValidate(rawBody, PollDeviceCommandsDTO.class);
        try {
            return Result.success(protocolAdapter.claimCommands(tenantId, terminalId, poll.afterVersion(), poll.limit(),
                    rawBody, nonce, signature, requestCertificate(request), requestPath(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/commands/{commandId}/acknowledgements")
    @Operation(
            summary = "确认设备命令处理结果",
            description = "用途：回报设备对指定命令的执行成功或失败结果。使用：传 commandId、AcknowledgeDeviceCommandDTO 和设备签名；HTTP 202 表示确认已受理待处理，HTTP 200 表示已记录。")
    public ResponseEntity<Result<DeviceCommandAckVO>> acknowledgeCommand(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID commandId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) throw new BizException("PAYLOAD_TOO_LARGE", "Command result is too large");
        AcknowledgeDeviceCommandDTO acknowledgement = parseAndValidate(rawBody, AcknowledgeDeviceCommandDTO.class);
        try {
            DeviceCommandAckOutcome outcome = protocolAdapter.acknowledgeCommand(tenantId, terminalId, commandId,
                    acknowledgement, rawBody, nonce, signature, requestCertificate(request), requestPath(request));
            return ResponseEntity.status(outcome.recorded() ? HttpStatus.ACCEPTED : HttpStatus.OK)
                    .body(Result.success(outcome.acknowledgement()));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/events")
    @Operation(
            summary = "上报设备业务事件",
            description = "用途：上报消费、门禁或协议定义的设备事件，由设备服务持久化并分发给对应业务处理方。使用：提交 SubmitDeviceEventDTO 原始体并签名；HTTP 202/回执状态表示已受理，不代表业务交易已完成。")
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
            DeviceEventReceiptVO receipt = protocolAdapter.submitEvent(tenantId, terminalId, event, rawBody, nonce,
                    signature, certificate);
            HttpStatus status = receipt.receiptStatus() == DeviceEventReceiptStatus.ACCEPTED
                    ? HttpStatus.ACCEPTED : HttpStatus.OK;
            return ResponseEntity.status(status).body(Result.success(receipt));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/debits")
    @Operation(
            summary = "提交在线消费扣款",
            description = "用途：终端在线时发起一笔消费交易。账户先扣可用余额，金额不足时可继续扣减当前卡片和终端匹配的有效预留。使用：提交含账户、卡片、金额、设备序列号和稳定消息标识的消费事件，并提供设备签名。reservationId 和 tokenVersion 也用于允许超时后离线故障切换。业务拒绝按交易结果返回，不得转换为离线成功；没有有效预留的未知结果必须使用原 messageId 查询状态。")
    public Result<DeviceDebitVO> submitOnlineDebit(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device debit payload is too large");
        }
        SubmitDeviceEventDTO debit = parseAndValidate(rawBody, SubmitDeviceEventDTO.class);
        X509Certificate certificate = requestCertificate(request);
        try {
            return Result.success(protocolAdapter.submitDebit(tenantId, terminalId, debit, rawBody, nonce,
                    signature, certificate));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @GetMapping("/transactions/{messageId}/status")
    @Operation(
            summary = "查询设备消费结果",
            description = "用途：确认指定终端消息是否已完成风险判断和账户记账。使用：传 messageId 和 localSeqNo，并对查询请求签名。终端超时后应先查询该接口，再决定同键重试。")
    public Result<DeviceDebitVO> getDebitStatus(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID messageId,
            @RequestParam @Positive long localSeqNo,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @RequestBody(required = false) byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody != null && rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device status request body is too large");
        }
        try {
            return Result.success(protocolAdapter.getDebitStatus(tenantId, terminalId, messageId, localSeqNo,
                    bodyOrEmpty(rawBody), nonce, signature, requestCertificate(request), requestPath(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @GetMapping("/cards/{cardId}/offline-policy")
    @Operation(
            summary = "查询卡片离线消费策略",
            description = "用途：终端读取服务端针对该卡片和终端下发的离线策略快照。使用：传 cardId 并签名请求，按策略版本、额度、有效期和终端本地规则执行。expiresAt 为 null 表示预留永久有效。策略存在不代表当前允许生产离线消费。")
    public Result<DeviceOfflinePolicyVO> getOfflinePolicy(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID cardId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @RequestBody(required = false) byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody != null && rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Offline policy request body is too large");
        }
        try {
            return Result.success(protocolAdapter.getOfflinePolicy(tenantId, terminalId, cardId, bodyOrEmpty(rawBody),
                    nonce, signature, requestCertificate(request), requestPath(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/reconciliations/reservations")
    @Operation(
            summary = "确认终端流水收敛并释放过期预留",
            description = "用途：终端完成所有本地消费流水补传并确认业务结果后，通知服务端释放该卡片和终端绑定的过期预留。使用：提交 DeviceReservationReconciliationDTO 原始体并提供设备 mTLS 证书、nonce 和签名。永久预留和待复核预留不会释放，重复请求按账户服务幂等处理。")
    public Result<DeviceReservationReconciliationVO> completeReservationReconciliation(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device reconciliation request is too large");
        }
        DeviceReservationReconciliationDTO reconciliation = parseAndValidate(rawBody,
                DeviceReservationReconciliationDTO.class);
        try {
            return Result.success(protocolAdapter.completeReservationReconciliation(tenantId, terminalId,
                    reconciliation, rawBody, nonce, signature, requestCertificate(request), requestPath(request)));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/heartbeat")
    @Operation(
            summary = "上报设备心跳",
            description = "用途：更新设备最近在线时间及运行状态。使用：提交 DeviceHeartbeatDTO 原始请求体并提供设备 nonce、签名和证书。HTTP 202 表示心跳已受理，连接状态由服务端观测更新。")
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
            DeviceHeartbeatReceiptVO receipt = protocolAdapter.submitHeartbeat(tenantId, terminalId, heartbeat, rawBody,
                    nonce, signature, certificate);
            HttpStatus status = receipt.receiptStatus() == DeviceHeartbeatReceiptStatus.ACCEPTED
                    ? HttpStatus.ACCEPTED : HttpStatus.OK;
            return ResponseEntity.status(status).body(Result.success(receipt));
        } catch (DeviceMessageVerificationException exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device message verification failed");
        }
    }

    @PostMapping("/shadow/reports")
    @Operation(
            summary = "上报设备实际状态",
            description = "用途：将设备当前配置或运行状态写入设备影子 reported 部分。使用：提交 DeviceShadowReportDTO 和设备签名，携带报告版本以支持冲突检测。受理回执不表示管理侧期望值已收敛。")
    public ResponseEntity<Result<DeviceShadowReportReceiptVO>> submitShadowReport(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("X-Device-Nonce") @NotBlank @Size(min = 22, max = 128) String nonce,
            @RequestHeader("X-Device-Signature") @NotBlank @Size(min = 32, max = 8192) String signature,
            @Valid @RequestBody byte[] rawBody,
            HttpServletRequest request) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device shadow report is too large");
        }
        DeviceShadowReportDTO report = parseAndValidate(rawBody, DeviceShadowReportDTO.class);
        try {
            DeviceShadowReportReceiptVO receipt = protocolAdapter.submitShadowReport(tenantId, terminalId, report, rawBody,
                    nonce, signature, requestCertificate(request));
            HttpStatus status = receipt.receiptStatus() == DeviceShadowReportReceiptStatus.ACCEPTED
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

    private static byte[] bodyOrEmpty(byte[] rawBody) {
        return rawBody == null ? new byte[0] : rawBody;
    }

    private static String requestPath(HttpServletRequest request) {
        String query = request.getQueryString();
        return query == null ? request.getRequestURI() : request.getRequestURI() + "?" + query;
    }
}
