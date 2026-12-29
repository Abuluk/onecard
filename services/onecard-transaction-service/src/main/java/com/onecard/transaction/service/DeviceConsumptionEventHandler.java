package com.onecard.transaction.service;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.exception.BizException;
import com.onecard.device.api.DeviceConsumptionDigest;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.vo.VoucherRedemptionVO;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Service
public class DeviceConsumptionEventHandler {

    private static final int MAX_EVENT_BYTES = 256 * 1024;

    private final JsonMapper jsonMapper;
    private final DeviceConsumptionInboxMapper inboxMapper;
    private final TransactionDebitService transactionService;
    private final OfflineReviewService offlineReviewService;
    private final VoucherRedemptionService voucherRedemptions;
    private final ConsumptionDiscountService discounts;

    @Autowired
    public DeviceConsumptionEventHandler(JsonMapper jsonMapper, DeviceConsumptionInboxMapper inboxMapper,
            TransactionDebitService transactionService, OfflineReviewService offlineReviewService,
            VoucherRedemptionService voucherRedemptions, ConsumptionDiscountService discounts) {
        this.jsonMapper = jsonMapper;
        this.inboxMapper = inboxMapper;
        this.transactionService = transactionService;
        this.offlineReviewService = offlineReviewService;
        this.voucherRedemptions = voucherRedemptions;
        this.discounts = discounts;
    }

    public DeviceConsumptionEventHandler(JsonMapper jsonMapper, DeviceConsumptionInboxMapper inboxMapper,
            TransactionDebitService transactionService, OfflineReviewService offlineReviewService,
            VoucherRedemptionService voucherRedemptions) {
        this(jsonMapper, inboxMapper, transactionService, offlineReviewService, voucherRedemptions, null);
    }

    public DeviceConsumptionEventHandler(JsonMapper jsonMapper, DeviceConsumptionInboxMapper inboxMapper,
            TransactionDebitService transactionService, OfflineReviewService offlineReviewService) {
        this(jsonMapper, inboxMapper, transactionService, offlineReviewService, null);
    }

    public HandleResult handle(byte[] body) {
        return process(validate(body), false);
    }

    public TransactionDebit submitOnline(@Valid TransactionDeviceConsumptionDTO request) {
        DeviceEventDTO event = validate(new DeviceEventDTO(request.tenantId(), request.terminalId(),
                request.messageId(), request.schemaVersion(), request.localSeqNo(), request.payloadDigest(),
                request.issuedAt(), request.occurredAt(), DeviceEventType.CONSUMPTION, request.payload()));
        if (!"ONLINE".equals(mode(event.payload()))) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Synchronous device debit must use ONLINE mode");
        }
        String operationId = operationId(event);
        process(event, true);
        TransactionDebit debit = transactionService.find(operationId);
        if (debit != null) return debit;
        VoucherRedemptionVO redemption = voucherRedemptions == null ? null : voucherRedemptions.find(operationId);
        if (redemption != null && "REDEEMED".equals(redemption.status())
                && new BigDecimal(redemption.accountAmount()).signum() == 0) {
            JsonNode payload = event.payload();
            return new TransactionDebit(operationId, uuid(payload, "accountId"), uuid(payload, "cardId"),
                    BigDecimal.ZERO.setScale(2), currency(payload, "currency"), "VOUCHER_REDEMPTION",
                    uuid(payload, "voucherClaimId").toString(), event.occurredAt(), TransactionDebit.State.COMPLETED,
                    null, null, TransactionDebit.AccountProtocol.COMMAND, null);
        }
        return transactionService.get(operationId);
    }

    public DeviceEventDTO validate(byte[] body) {
        if (body != null && body.length > MAX_EVENT_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Device consumption event exceeds 256 KiB");
        }
        try {
            return validate(jsonMapper.readValue(body, DeviceEventDTO.class));
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption event is invalid");
        }
    }

    private DeviceEventDTO validate(DeviceEventDTO event) {
        if (event == null || event.eventType() != DeviceEventType.CONSUMPTION) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption consumer received another event type");
        }
        if (event.schemaVersion() != 1 || event.messageId() == null || event.tenantId() == null
                || event.tenantId().isBlank() || event.tenantId().length() > 64 || event.terminalId() == null
                || event.terminalId().isBlank() || event.terminalId().length() > 128 || event.localSeqNo() < 1
                || event.issuedAt() == null || event.occurredAt() == null) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption event identity is invalid");
        }
        if (operationId(event).length() > 128) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Derived device operation identity is too long");
        }
        String digest;
        try {
            digest = DeviceConsumptionDigest.calculate(event.payload(), jsonMapper);
        } catch (IllegalArgumentException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption payload must be an object");
        }
        if (!digest.equals(event.payloadDigest())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device event payload digest is invalid");
        }
        JsonNode payload = event.payload();
        uuid(payload, "accountId");
        uuid(payload, "cardId");
        text(payload, "amount");
        currency(payload, "currency");
        String sourceRef = payload.path("sourceRef").asText(event.messageId().toString());
        if (sourceRef.isBlank() || sourceRef.length() > 128) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption source reference is invalid");
        }
        String mode = mode(payload);
        if (payload.hasNonNull("voucherClaimId")) {
            uuid(payload, "voucherClaimId");
            if (!"ONLINE".equals(mode)) {
                throw new BizException("VOUCHER_OFFLINE_UNAVAILABLE", "Voucher redemption requires an online transaction");
            }
            if (amount(payload, "amount").compareTo(amount(payload, "purchaseAmount")) != 0) {
                throw new BizException("DEVICE_EVENT_CONFLICT",
                        "Consumption amount must match the purchase amount when a voucher is presented");
            }
        }
        return event;
    }

    private HandleResult process(DeviceEventDTO event, boolean synchronousOnline) {
        JsonNode payload = event.payload();
        UUID accountId = uuid(payload, "accountId");
        UUID cardId = uuid(payload, "cardId");
        String amount = text(payload, "amount");
        CurrencyCode currency = currency(payload, "currency");
        String sourceRef = payload.path("sourceRef").asText(event.messageId().toString());
        String operationId = operationId(event);
        String mode = mode(payload);
        ReservationAuthorization authorization = reservationAuthorization(payload);
        DeviceConsumptionInboxMapper.Claim claim = inboxMapper.claim(event.messageId().toString(), event.tenantId(),
                event.terminalId(), event.localSeqNo(), event.payloadDigest(), operationId, mode, Instant.now());
        if (claim == DeviceConsumptionInboxMapper.Claim.CONFLICT) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device consumption message conflicts with stored data");
        }
        if (claim == DeviceConsumptionInboxMapper.Claim.BUSY) {
            throw new BizException("DEVICE_CONSUMPTION_IN_PROGRESS", "Device consumption identity is being processed");
        }

        if (claim == DeviceConsumptionInboxMapper.Claim.DUPLICATE) {
            if ("ONLINE".equals(mode)) {
                if (offlineReviewService.find(operationId) != null) {
                    throw new BizException("IDEMPOTENCY_CONFLICT", "Operation identity belongs to an offline transaction");
                }
                if (!synchronousOnline) return HandleResult.DUPLICATE;
            } else if (transactionService.find(operationId) == null) {
                if (offlineReviewService.find(operationId) == null) {
                    throw new BizException("DEVICE_EVENT_CONFLICT", "Processed consumption has no durable transaction");
                }
                offlineReviewService.advance(operationId);
                return HandleResult.DUPLICATE;
            }
        }

        try {
            TransactionDebit existing = transactionService.find(operationId);
            boolean online = "ONLINE".equals(mode);
            String purchaseAmount = amount;
            if (discounts != null && online) {
                purchaseAmount = discounts.quote(operationId, accountId, event.occurredAt(), amount(payload, "amount"), existing != null)
                        .discountedAmount().toPlainString();
            } else if (discounts != null && existing != null) {
                purchaseAmount = discounts.quote(operationId, accountId, event.occurredAt(), amount(payload, "amount"), true)
                        .discountedAmount().toPlainString();
            }
            VoucherRedemptionVO redemption = reserveVoucher(payload, operationId, accountId, event.tenantId(),
                    event.terminalId(), event.occurredAt(), purchaseAmount);
            if (redemption != null && new BigDecimal(redemption.accountAmount()).signum() == 0) {
                inboxMapper.processed(event.messageId().toString(), Instant.now());
                return HandleResult.PROCESSED;
            }
            String debitAmount = redemption == null ? purchaseAmount : redemption.accountAmount();
            DebitFundsDTO onlineRequest = new DebitFundsDTO(operationId, accountId, cardId, debitAmount, currency,
                    "DEVICE_CONSUMPTION", sourceRef,
                    authorization == null ? null : authorization.reservationId(),
                    authorization == null ? null : event.terminalId(),
                    authorization == null ? null : authorization.tokenVersion());
            if (existing != null) {
                transactionService.submit(onlineRequest);
                if ("OFFLINE".equals(mode)) {
                    OfflineAcceptedDTO offlineRequest = offlineRequest(event, payload, operationId, accountId, cardId,
                            amount, currency);
                    offlineReviewService.registerOnlineReconciliation(offlineRequest);
                    offlineReviewService.advance(operationId);
                }
            } else if ("OFFLINE".equals(mode)) {
                offlineReviewService.register(offlineRequest(event, payload, operationId, accountId, cardId, debitAmount,
                        currency));
            } else if (offlineReviewService.find(operationId) != null) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Operation identity belongs to an offline transaction");
            } else {
                transactionService.submit(onlineRequest);
            }
            inboxMapper.processed(event.messageId().toString(), Instant.now());
            return HandleResult.PROCESSED;
        } catch (RuntimeException exception) {
            if (payload.hasNonNull("voucherClaimId")) releaseVoucherWhenNoDebitExists(operationId, exception);
            inboxMapper.failed(event.messageId().toString(), exception.getClass().getSimpleName(), Instant.now());
            throw exception;
        }
    }

    private void releaseVoucherWhenNoDebitExists(String operationId, RuntimeException originalFailure) {
        if (voucherRedemptions == null) return;
        try {
            if (transactionService.find(operationId) == null) voucherRedemptions.release(operationId);
        } catch (RuntimeException releaseFailure) {
            originalFailure.addSuppressed(releaseFailure);
        }
    }

    private VoucherRedemptionVO reserveVoucher(JsonNode payload, String operationId, UUID accountId,
            String tenantId, String terminalId, Instant occurredAt, String purchaseAmount) {
        if (!payload.hasNonNull("voucherClaimId")) return null;
        if (voucherRedemptions == null) {
            throw new BizException("VOUCHER_UNAVAILABLE", "Voucher redemption service is unavailable");
        }
        UUID claimId = uuid(payload, "voucherClaimId");
        return voucherRedemptions.reserve(operationId, claimId, accountId, tenantId, terminalId, occurredAt,
                new BigDecimal(purchaseAmount));
    }

    private static BigDecimal amount(JsonNode payload, String field) {
        try {
            BigDecimal value = new BigDecimal(text(payload, field));
            if (value.signum() <= 0) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException invalidAmount) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption amount is invalid: " + field);
        }
    }

    private static String operationId(DeviceEventDTO event) {
        return event.tenantId() + ":" + event.terminalId() + ":" + event.messageId();
    }

    private static String mode(JsonNode payload) {
        String mode = payload.path("mode").asText("ONLINE");
        if (!"ONLINE".equals(mode) && !"OFFLINE".equals(mode)) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption mode is invalid");
        }
        return mode;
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
        if (value == null || value.isBlank()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption payload field is missing: " + field);
        }
        return value;
    }

    private static CurrencyCode currency(JsonNode payload, String field) {
        try {
            return CurrencyCode.valueOf(text(payload, field));
        } catch (IllegalArgumentException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Consumption currency is invalid");
        }
    }

    private static long tokenVersion(JsonNode payload) {
        JsonNode value = payload.get("tokenVersion");
        if (value == null || !value.isNumber()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline token version is invalid");
        }
        try {
            String raw = value.asString();
            if (!raw.matches("0|[1-9]\\d*")) throw new NumberFormatException();
            return Long.parseLong(raw);
        } catch (NumberFormatException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline token version is invalid");
        }
    }

    private static ReservationAuthorization reservationAuthorization(JsonNode payload) {
        boolean hasReservationId = payload.has("reservationId");
        boolean hasTokenVersion = payload.has("tokenVersion");
        if (!hasReservationId && !hasTokenVersion) return null;
        if (hasReservationId != hasTokenVersion) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline authorization fields must be provided together");
        }
        return new ReservationAuthorization(uuid(payload, "reservationId"), tokenVersion(payload));
    }

    private static OfflineAcceptedDTO offlineRequest(DeviceEventDTO event, JsonNode payload, String operationId,
            UUID accountId, UUID cardId, String amount, CurrencyCode currency) {
        return new OfflineAcceptedDTO(operationId, event.tenantId(), event.terminalId(), event.localSeqNo(),
                uuid(payload, "reservationId"), accountId, cardId, amount, currency, tokenVersion(payload),
                event.occurredAt());
    }

    private record ReservationAuthorization(UUID reservationId, long tokenVersion) {
    }

    public enum HandleResult {
        PROCESSED,
        DUPLICATE
    }
}
