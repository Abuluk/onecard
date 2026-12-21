package com.onecard.device.adapter;

import com.onecard.device.dto.AcknowledgeDeviceCommandDTO;
import com.onecard.device.dto.DeviceActivationDTO;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.dto.DeviceShadowReportDTO;
import com.onecard.device.dto.DeviceReservationReconciliationDTO;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.service.DeviceCommandAckOutcome;
import com.onecard.device.vo.DeviceActivationVO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.device.vo.DeviceCommandBatchVO;
import com.onecard.device.vo.DeviceEventReceiptVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceReservationReconciliationVO;
import com.onecard.device.vo.DeviceHeartbeatReceiptVO;
import com.onecard.device.vo.DeviceShadowReportReceiptVO;

import java.security.cert.X509Certificate;
import java.util.UUID;

public interface DeviceProtocolAdapter {

    DeviceActivationVO activate(String tenantId, String terminalId, DeviceActivationDTO request, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate);

    DeviceCommandBatchVO pollCommands(String tenantId, String terminalId, long afterVersion, int limit,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath);

    DeviceCommandBatchVO claimCommands(String tenantId, String terminalId, long afterVersion, int limit,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath);

    DeviceCommandAckOutcome acknowledgeCommand(String tenantId, String terminalId, UUID commandId,
            AcknowledgeDeviceCommandDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath);

    DeviceEventReceiptVO submitEvent(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate);

    DeviceDebitVO submitDebit(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate);

    DeviceDebitVO getDebitStatus(String tenantId, String terminalId, UUID messageId, long localSeqNo,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath);

    DeviceOfflinePolicyVO getOfflinePolicy(String tenantId, String terminalId, UUID cardId, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate, String requestPath);

    DeviceReservationReconciliationVO completeReservationReconciliation(String tenantId, String terminalId,
            DeviceReservationReconciliationDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath);

    DeviceHeartbeatReceiptVO submitHeartbeat(String tenantId, String terminalId, DeviceHeartbeatDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate);

    DeviceShadowReportReceiptVO submitShadowReport(String tenantId, String terminalId,
            DeviceShadowReportDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate);
}
