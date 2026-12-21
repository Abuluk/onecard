package com.onecard.device.adapter;

import com.onecard.device.dto.AcknowledgeDeviceCommandDTO;
import com.onecard.device.dto.DeviceActivationDTO;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.dto.DeviceShadowReportDTO;
import com.onecard.device.dto.DeviceReservationReconciliationDTO;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.service.DeviceActivationService;
import com.onecard.device.service.DeviceCommandAckOutcome;
import com.onecard.device.service.DeviceCommandProtocolService;
import com.onecard.device.service.DeviceEventService;
import com.onecard.device.service.DeviceOnlineDebitService;
import com.onecard.device.service.DeviceOfflinePolicyProtocolService;
import com.onecard.device.service.DeviceHeartbeatService;
import com.onecard.device.service.DeviceShadowReportService;
import com.onecard.device.vo.DeviceActivationVO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.device.vo.DeviceCommandBatchVO;
import com.onecard.device.vo.DeviceEventReceiptVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceReservationReconciliationVO;
import com.onecard.device.vo.DeviceHeartbeatReceiptVO;
import com.onecard.device.vo.DeviceShadowReportReceiptVO;
import org.springframework.stereotype.Component;

import java.security.cert.X509Certificate;
import java.util.UUID;

@Component
public class HttpsJsonDeviceProtocolAdapter implements DeviceProtocolAdapter {

    private final DeviceActivationService activationService;
    private final DeviceCommandProtocolService commandService;
    private final DeviceEventService eventService;
    private final DeviceOnlineDebitService onlineDebitService;
    private final DeviceOfflinePolicyProtocolService offlinePolicyService;
    private final DeviceHeartbeatService heartbeatService;
    private final DeviceShadowReportService shadowReportService;

    public HttpsJsonDeviceProtocolAdapter(DeviceActivationService activationService,
            DeviceCommandProtocolService commandService, DeviceEventService eventService,
            DeviceOnlineDebitService onlineDebitService, DeviceOfflinePolicyProtocolService offlinePolicyService,
            DeviceHeartbeatService heartbeatService,
            DeviceShadowReportService shadowReportService) {
        this.activationService = activationService;
        this.commandService = commandService;
        this.eventService = eventService;
        this.onlineDebitService = onlineDebitService;
        this.offlinePolicyService = offlinePolicyService;
        this.heartbeatService = heartbeatService;
        this.shadowReportService = shadowReportService;
    }

    @Override
    public DeviceActivationVO activate(String tenantId, String terminalId, DeviceActivationDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        return activationService.activate(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
    }

    @Override
    public DeviceCommandBatchVO pollCommands(String tenantId, String terminalId, long afterVersion, int limit,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath) {
        return commandService.poll(tenantId, terminalId, afterVersion, limit, rawBody, nonce, signature, certificate,
                requestPath);
    }

    @Override
    public DeviceCommandBatchVO claimCommands(String tenantId, String terminalId, long afterVersion, int limit,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath) {
        return commandService.claim(tenantId, terminalId, afterVersion, limit, rawBody, nonce, signature, certificate,
                requestPath);
    }

    @Override
    public DeviceCommandAckOutcome acknowledgeCommand(String tenantId, String terminalId, UUID commandId,
            AcknowledgeDeviceCommandDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath) {
        return commandService.acknowledge(tenantId, terminalId, commandId, request, rawBody, nonce, signature,
                certificate, requestPath);
    }

    @Override
    public DeviceEventReceiptVO submitEvent(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        return eventService.submit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
    }

    @Override
    public DeviceDebitVO submitDebit(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        return onlineDebitService.submit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
    }

    @Override
    public DeviceDebitVO getDebitStatus(String tenantId, String terminalId, UUID messageId, long localSeqNo,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath) {
        return onlineDebitService.getStatus(tenantId, terminalId, messageId, localSeqNo, rawBody, nonce,
                signature, certificate, requestPath);
    }

    @Override
    public DeviceOfflinePolicyVO getOfflinePolicy(String tenantId, String terminalId, UUID cardId, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate, String requestPath) {
        return offlinePolicyService.get(tenantId, terminalId, cardId, rawBody, nonce, signature, certificate,
                requestPath);
    }

    @Override
    public DeviceReservationReconciliationVO completeReservationReconciliation(String tenantId, String terminalId,
            DeviceReservationReconciliationDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath) {
        return offlinePolicyService.completeReconciliation(tenantId, terminalId, request, rawBody, nonce, signature,
                certificate, requestPath);
    }

    @Override
    public DeviceHeartbeatReceiptVO submitHeartbeat(String tenantId, String terminalId, DeviceHeartbeatDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        return heartbeatService.submit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
    }

    @Override
    public DeviceShadowReportReceiptVO submitShadowReport(String tenantId, String terminalId,
            DeviceShadowReportDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate) {
        return shadowReportService.submit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
    }
}
