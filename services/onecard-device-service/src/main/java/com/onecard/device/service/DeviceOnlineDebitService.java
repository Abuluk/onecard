package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import feign.FeignException;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.security.cert.X509Certificate;
import java.util.Set;
import java.util.UUID;

@Service
public class DeviceOnlineDebitService {

    private static final Set<String> VOUCHER_REJECTIONS = Set.of("VOUCHER_CLAIM_NOT_FOUND",
            "VOUCHER_CLAIM_UNAVAILABLE", "VOUCHER_EXPIRED", "VOUCHER_THRESHOLD_NOT_MET", "VOUCHER_EXHAUSTED",
            "VOUCHER_NOT_APPLICABLE");

    private final DeviceEventService eventService;
    private final TransactionServiceClient transactionClient;
    private final JsonMapper json;

    public DeviceOnlineDebitService(DeviceEventService eventService, TransactionServiceClient transactionClient,
            JsonMapper json) {
        this.eventService = eventService;
        this.transactionClient = transactionClient;
        this.json = json;
    }

    public DeviceDebitVO submit(String tenantId, String terminalId, SubmitDeviceEventDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        eventService.authorizeOnlineDebit(tenantId, terminalId, request, rawBody, nonce, signature, certificate);
        TransactionDeviceConsumptionDTO consumption = new TransactionDeviceConsumptionDTO(tenantId, terminalId,
                request.messageId(), request.schemaVersion(), request.localSeqNo(), request.payloadDigest(),
                request.issuedAt(), request.occurredAt(), request.payload());
        String operationId = tenantId + ":" + terminalId + ":" + request.messageId();
        Result<TransactionDebitVO> result;
        try {
            result = transactionClient.submitDeviceConsumption(consumption);
        } catch (FeignException.BadRequest exception) {
            String code = responseCode(exception);
            if (request.payload().hasNonNull("voucherClaimId") && VOUCHER_REJECTIONS.contains(code)) {
                return new DeviceDebitVO(operationId, "REJECTED", null, null, code);
            }
            throw exception;
        }
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            if (result != null && ("IDEMPOTENCY_CONFLICT".equals(result.code())
                    || "DEVICE_EVENT_CONFLICT".equals(result.code())
                    || "OFFLINE_RESERVATION_UNAVAILABLE".equals(result.code()))) {
                throw new BizException(result.code(), "Device debit identity conflicts with a stored transaction");
            }
            throw new BizException("TRANSACTION_UNAVAILABLE", "Transaction result is unresolved");
        }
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
        Result<TransactionDebitVO> result;
        try {
            result = transactionClient.getDebit(operationId);
        } catch (FeignException.NotFound exception) {
            if ("NOT_FOUND".equals(responseCode(exception))) {
                throw new BizException("NOT_FOUND", "Transaction operation was not found");
            }
            throw exception;
        }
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

    private String responseCode(FeignException exception) {
        try {
            return json.readTree(exception.contentUTF8()).path("code").asText("");
        } catch (JacksonException malformedResponse) {
            return "";
        }
    }

    private static DeviceDebitVO toResponse(TransactionDebitVO debit) {
        return new DeviceDebitVO(debit.operationId(), debit.state(), debit.journalId(), debit.riskReason(),
                debit.accountReason());
    }
}
