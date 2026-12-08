package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.UUID;

@Service
public class DeviceOnlineDebitService {

    private final DeviceEventService eventService;
    private final TransactionServiceClient transactionClient;

    public DeviceOnlineDebitService(DeviceEventService eventService, TransactionServiceClient transactionClient) {
        this.eventService = eventService;
        this.transactionClient = transactionClient;
    }

    public DeviceDebitVO submit(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        eventService.authorizeOnlineDebit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
        TransactionDeviceConsumptionDTO consumption = new TransactionDeviceConsumptionDTO(tenantId, terminalId,
                request.messageId(), request.schemaVersion(), request.localSeqNo(), request.payloadDigest(),
                request.issuedAt(), request.occurredAt(), request.payload());
        Result<TransactionDebitVO> result = transactionClient.submitDeviceConsumption(consumption);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            if (result != null && ("IDEMPOTENCY_CONFLICT".equals(result.code())
                    || "DEVICE_EVENT_CONFLICT".equals(result.code())
                    || "OFFLINE_RESERVATION_UNAVAILABLE".equals(result.code()))) {
                throw new BizException(result.code(), "Device debit identity conflicts with a stored transaction");
            }
            throw new BizException("TRANSACTION_UNAVAILABLE", "Transaction result is unresolved");
        }
        String operationId = tenantId + ":" + terminalId + ":" + request.messageId();
        if (!operationId.equals(result.data().operationId())) {
            throw new BizException("TRANSACTION_UNAVAILABLE", "Transaction service returned an unexpected identity");
        }
        return toResponse(result.data());
    }

    public DeviceDebitVO getStatus(String tenantId, String terminalId, UUID messageId, long localSeqNo,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate, String requestPath) {
        eventService.verifyDebitStatusIdentity(tenantId, terminalId, messageId, localSeqNo, rawBody, nonce,
                signature, certificate, requestPath);
        String operationId = tenantId + ":" + terminalId + ":" + messageId;
        Result<TransactionDebitVO> result = transactionClient.getDebit(operationId);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            if (result != null && "NOT_FOUND".equals(result.code())) {
                throw new BizException("NOT_FOUND", "Transaction operation was not found");
            }
            throw new BizException("TRANSACTION_UNAVAILABLE", "Transaction result is unresolved");
        }
        if (!operationId.equals(result.data().operationId())) {
            throw new BizException("TRANSACTION_UNAVAILABLE", "Transaction service returned an unexpected identity");
        }
        if (eventService.hasOfflineConsumptionEvent(tenantId, terminalId, messageId)
                && ("REJECTED".equals(result.data().state())
                        || "COMPLETED".equals(result.data().state()) && result.data().journalId() != null)) {
            return new DeviceDebitVO(operationId, "PROCESSING", null, result.data().riskReason(),
                    "OFFLINE_RECONCILIATION_PENDING");
        }
        return toResponse(result.data());
    }

    private static DeviceDebitVO toResponse(TransactionDebitVO debit) {
        return new DeviceDebitVO(debit.operationId(), debit.state(), debit.journalId(), debit.riskReason(),
                debit.accountReason());
    }
}
