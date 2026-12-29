package com.onecard.risk.service;

import com.onecard.common.exception.BizException;
import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.mapper.RiskManagementCommandMapper;
import com.onecard.risk.mapper.RiskManagementCommandMapper.Command;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class RiskManagementService {
    private final RiskManagementCommandMapper mapper;
    private final RiskDecisionService risk;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public RiskManagementService(RiskManagementCommandMapper mapper, RiskDecisionService risk, ObjectMapper json,
            PlatformTransactionManager transactionManager) {
        this.mapper = mapper;
        this.risk = risk;
        this.json = json;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public RiskRuleVersionVO publish(String operationId, PublishRiskRulesDTO request, String actor) {
        return execute(operationId, "PUBLISH", List.of(actor, request), RiskRuleVersionVO.class,
                () -> risk.publish(request, actor));
    }

    public RiskRuleVersionVO rollback(String operationId, long versionId, String reason, String actor) {
        return execute(operationId, "ROLLBACK", List.of(actor, versionId, reason), RiskRuleVersionVO.class,
                () -> risk.rollback(versionId, reason, actor));
    }

    public RiskRuleVersionVO saveDraft(String operationId, PublishRiskRulesDTO request, String actor) {
        return execute(operationId, "RULE_DRAFT", List.of(actor, request), RiskRuleVersionVO.class,
                () -> risk.saveDraft(request, actor));
    }

    public RiskRuleVersionVO activate(String operationId, long versionId, String reason, String actor) {
        return execute(operationId, "RULE_ACTIVATE", List.of(actor, versionId, reason), RiskRuleVersionVO.class,
                () -> risk.activate(versionId, reason, actor));
    }

    public BlacklistEntryVO addBlacklist(String operationId, AddBlacklistDTO request, String actor) {
        return execute(operationId, "BLACKLIST_ADD", List.of(actor, request), BlacklistEntryVO.class,
                () -> risk.addBlacklist(request, actor));
    }

    public void revokeBlacklist(String operationId, UUID entryId, String reason, String actor) {
        execute(operationId, "BLACKLIST_REVOKE", List.of(actor, entryId, reason), Boolean.class, () -> {
            risk.revokeBlacklist(entryId, reason, actor);
            return Boolean.TRUE;
        });
    }

    private <T> T execute(String operationId, String type, Object request, Class<T> resultType, Supplier<T> work) {
        if (operationId == null || operationId.isBlank() || operationId.length() > 128) {
            throw new BizException("VALIDATION_ERROR", "Invalid management operation identifier");
        }
        String hash = hash(json.writeValueAsString(List.of(type, request)));
        try {
            return transaction.execute(status -> {
                Command existing = mapper.find(operationId);
                if (existing != null) return result(existing, type, hash, resultType);
                mapper.begin(operationId, type, hash);
                T value;
                try {
                    value = work.get();
                } catch (BizException exception) {
                    if ("NOT_FOUND".equals(exception.getCode())) {
                        throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage(), exception);
                    }
                    throw exception;
                }
                mapper.complete(operationId, json.writeValueAsString(value));
                return value;
            });
        } catch (DuplicateKeyException duplicate) {
            Command existing = mapper.find(operationId);
            if (existing == null) throw duplicate;
            return result(existing, type, hash, resultType);
        }
    }

    private <T> T result(Command command, String type, String hash, Class<T> resultType) {
        if (!command.type().equals(type) || !command.hash().equals(hash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Management operation content conflict");
        }
        return json.readValue(command.payload(), resultType);
    }

    private static String hash(String payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
