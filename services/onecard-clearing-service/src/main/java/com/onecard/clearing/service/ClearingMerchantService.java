package com.onecard.clearing.service;

import com.onecard.clearing.dto.ChangeClearingMerchantStatusDTO;
import com.onecard.clearing.dto.ClearingMerchantQuery;
import com.onecard.clearing.dto.CreateClearingMerchantDTO;
import com.onecard.clearing.dto.UpsertClearingMerchantTerminalDTO;
import com.onecard.clearing.mapper.ClearingMerchantMapper;
import com.onecard.clearing.vo.ClearingAdminAuditPageVO;
import com.onecard.clearing.vo.ClearingMerchantPageVO;
import com.onecard.clearing.vo.ClearingMerchantTerminalVO;
import com.onecard.clearing.vo.ClearingMerchantVO;
import com.onecard.common.exception.BizException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClearingMerchantService {
    private final ClearingMerchantMapper merchants;

    public ClearingMerchantService(ClearingMerchantMapper merchants) {
        this.merchants = merchants;
    }

    @Transactional(readOnly = true)
    public ClearingMerchantPageVO list(ClearingMerchantQuery query) {
        return merchants.page(query.search(), query.page(), query.size());
    }

    @Transactional(readOnly = true)
    public java.util.List<ClearingMerchantTerminalVO> terminals(String merchantId) {
        requireMerchant(merchantId);
        return merchants.terminals(merchantId);
    }

    @Transactional
    public ClearingMerchantVO create(CreateClearingMerchantDTO request, String actor) {
        String requestHash = hash(request.merchantId(), request.name(), request.category(), request.area(),
                request.tenantId(), request.terminalId(), request.windowName());
        ClearingMerchantMapper.Operation repeated = merchants.findOperation(request.operationId().toString());
        if (repeated != null) {
            requireSameOperation(repeated, requestHash, "MERCHANT_CREATED", "MERCHANT", request.merchantId());
            return requireMerchant(request.merchantId());
        }
        if (merchants.exists(request.merchantId())) {
            throw new BizException("MERCHANT_EXISTS", "Merchant ID is already registered");
        }
        ClearingMerchantTerminalVO terminal = merchants.terminal(request.tenantId(), request.terminalId());
        if (terminal != null) {
            throw new BizException("MERCHANT_TERMINAL_ALREADY_MAPPED", "Terminal is already mapped to a merchant");
        }
        try {
            return merchants.create(request.merchantId(), request.name().trim(), request.category().trim(),
                    request.area().trim(), request.tenantId().trim(), request.terminalId().trim(),
                    request.windowName().trim(), request.operationId().toString(), requestHash, actor);
        } catch (DuplicateKeyException conflict) {
            ClearingMerchantMapper.Operation retried = merchants.findOperation(request.operationId().toString());
            if (retried == null) throw conflict;
            requireSameOperation(retried, requestHash, "MERCHANT_CREATED", "MERCHANT", request.merchantId());
            return requireMerchant(request.merchantId());
        }
    }

    @Transactional
    public ClearingMerchantTerminalVO saveTerminal(String merchantId, UpsertClearingMerchantTerminalDTO request,
            String actor) {
        String tenantId = request.tenantId().trim();
        String terminalId = request.terminalId().trim();
        String windowName = request.windowName().trim();
        String entityId = tenantId + "/" + terminalId;
        String requestHash = hash(merchantId, tenantId, terminalId, windowName, request.reason().trim());
        ClearingMerchantMapper.Operation repeated = merchants.findOperation(request.operationId().toString());
        if (repeated != null) {
            requireSameOperation(repeated, requestHash, "MERCHANT_TERMINAL_SAVED", "MERCHANT_TERMINAL", entityId);
            return merchants.terminal(tenantId, terminalId);
        }
        ClearingMerchantVO merchant = requireMerchant(merchantId);
        if (!"ACTIVE".equals(merchant.status())) {
            throw new BizException("MERCHANT_PAUSED", "A paused merchant cannot receive active terminal mappings");
        }
        ClearingMerchantTerminalVO existing = merchants.terminal(tenantId, terminalId);
        if (existing != null && "ACTIVE".equals(existing.status()) && !merchantId.equals(existing.merchantId())) {
            throw new BizException("MERCHANT_TERMINAL_ALREADY_MAPPED",
                    "An active terminal must be paused before moving it to another merchant");
        }
        merchants.saveTerminal(merchantId, tenantId, terminalId, windowName, request.operationId().toString(),
                requestHash, actor, request.reason().trim());
        return merchants.terminal(tenantId, terminalId);
    }

    @Transactional
    public ClearingMerchantVO changeStatus(String merchantId, ChangeClearingMerchantStatusDTO request, String actor) {
        String requestHash = hash(merchantId, request.status(), request.reason().trim());
        ClearingMerchantMapper.Operation repeated = merchants.findOperation(request.operationId().toString());
        if (repeated != null) {
            requireSameOperation(repeated, requestHash, "MERCHANT_STATUS_CHANGED", "MERCHANT", merchantId);
            return requireMerchant(merchantId);
        }
        requireMerchant(merchantId);
        merchants.changeStatus(merchantId, request.status(), request.operationId().toString(), requestHash, actor,
                request.reason().trim());
        return requireMerchant(merchantId);
    }

    @Transactional(readOnly = true)
    public ClearingAdminAuditPageVO audit(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BizException("VALIDATION_ERROR", "Clearing audit page is invalid");
        }
        return merchants.auditPage(page, size);
    }

    private ClearingMerchantVO requireMerchant(String merchantId) {
        ClearingMerchantVO merchant = merchants.find(merchantId);
        if (merchant == null) throw new BizException("MERCHANT_NOT_FOUND", "Merchant was not found");
        return merchant;
    }

    private static void requireSameOperation(ClearingMerchantMapper.Operation operation, String requestHash,
            String action, String entityType, String entityId) {
        if (!operation.requestHash().equals(requestHash) || !operation.action().equals(action)
                || !operation.entityType().equals(entityType) || !operation.entityId().equals(entityId)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Clearing operation ID was used for another request");
        }
    }

    private static String hash(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String canonical = String.join("\u0000", values);
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
