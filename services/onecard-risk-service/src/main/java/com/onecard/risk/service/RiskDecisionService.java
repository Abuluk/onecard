package com.onecard.risk.service;

import com.onecard.common.exception.BizException;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.api.dto.RiskOutcome;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.api.dto.RiskTransactionMode;
import com.onecard.risk.mapper.RiskUsageMapper;
import com.onecard.risk.mapper.RiskUsageMapper.UsageRow;
import com.onecard.risk.mapper.RiskDecisionMapper;
import com.onecard.risk.mapper.RiskDecisionMapper.DecisionRow;
import com.onecard.risk.mapper.RiskRuleMapper;
import com.onecard.risk.mapper.RiskRuleMapper.RuleRow;
import com.onecard.risk.mapper.RiskAuditMapper;
import com.onecard.risk.mapper.RiskBlacklistMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RiskDecisionService {

    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final RiskAuditMapper auditMapper;
    private final RiskBlacklistMapper blacklistMapper;
    private final RiskUsageMapper usageMapper;
    private final RiskDecisionMapper decisionMapper;
    private final RiskRuleMapper ruleMapper;
    private final AccountCardStatusService accountStatusService;
    private final TransactionTemplate transaction;
    private final RiskRuleEvaluator evaluator = new RiskRuleEvaluator();

    public RiskDecisionService(RiskAuditMapper auditMapper, RiskBlacklistMapper blacklistMapper, RiskUsageMapper usageMapper,
            RiskDecisionMapper decisionMapper, RiskRuleMapper ruleMapper, AccountCardStatusService accountStatusService,
            PlatformTransactionManager transactionManager) {
        this.auditMapper = auditMapper;
        this.blacklistMapper = blacklistMapper;
        this.usageMapper = usageMapper;
        this.decisionMapper = decisionMapper;
        this.ruleMapper = ruleMapper;
        this.accountStatusService = accountStatusService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public RiskDecisionVO evaluate(EvaluateRiskDTO request) {
        BigDecimal amount = parseAmount(request.amount());
        String digest = digest(request);
        RiskDecisionVO recorded = transaction.execute(status -> findDecision(request.operationId(), digest));
        if (recorded != null && recorded.decision() != RiskDecision.UNAVAILABLE) return recorded;
        AccountCardStatusService.Status accountStatus = accountStatusService.check(request.accountId(), request.cardId());
        try {
            return transaction.execute(status -> {
            RiskDecisionVO existing = findDecision(request.operationId(), digest);
            if (existing != null && existing.decision() != RiskDecision.UNAVAILABLE) return existing;
            boolean retry = existing != null;
            RuleRow rules = ruleMapper.current();
            Instant transactionTime = request.occurredAt();
            if (accountStatus != AccountCardStatusService.Status.ACTIVE) {
                RiskDecision decision = request.mode() == RiskTransactionMode.OFFLINE_REPLAY
                        ? RiskDecision.NEED_REVIEW
                        : accountStatus == AccountCardStatusService.Status.REJECTED ? RiskDecision.REJECT : RiskDecision.UNAVAILABLE;
                return saveDecision(request, digest, amount, rules == null ? null : rules.versionId(), decision,
                        accountStatus == AccountCardStatusService.Status.REJECTED ? "ACCOUNT_CARD_REJECTED" : "ACCOUNT_UNAVAILABLE",
                        transactionTime, false, retry);
            }
            if (rules == null) {
                return saveDecision(request, digest, amount, null,
                        request.mode() == RiskTransactionMode.OFFLINE_REPLAY ? RiskDecision.NEED_REVIEW : RiskDecision.UNAVAILABLE,
                        "RULE_UNAVAILABLE",
                        transactionTime, false, retry);
            }
            LocalDate day = transactionTime.atZone(BUSINESS_ZONE).toLocalDate();
            UsageRow account = usageMapper.lock("ACCOUNT", request.accountId(), day);
            UsageRow card = usageMapper.lock("CARD", request.cardId(), day);
            boolean blacklisted = isBlacklisted("ACCOUNT", request.accountId(), transactionTime)
                    || isBlacklisted("CARD", request.cardId(), transactionTime);
            RiskRuleEvaluator.Reason reason = evaluator.evaluate(
                    new RiskRuleEvaluator.Limits(rules.accountSingle(), rules.accountDaily(), rules.accountCount()),
                    new RiskRuleEvaluator.Limits(rules.cardSingle(), rules.cardDaily(), rules.cardCount()), amount,
                    new RiskRuleEvaluator.Usage(account.totalAmount(), account.totalCount(), blacklisted),
                    new RiskRuleEvaluator.Usage(card.totalAmount(), card.totalCount(), blacklisted));
            RiskDecision decision = mapDecision(reason, request.mode());
            boolean reserve = decision == RiskDecision.PASS;
            if (reserve) {
                usageMapper.incrementReserved("ACCOUNT", request.accountId(), day, amount);
                usageMapper.incrementReserved("CARD", request.cardId(), day, amount);
            }
            String reasonCode = request.mode() == RiskTransactionMode.OFFLINE_REPLAY && reason == RiskRuleEvaluator.Reason.PASS
                    ? "DEVICE_EVIDENCE_UNVERIFIED" : reason.name();
            return saveDecision(request, digest, amount, rules.versionId(), decision, reasonCode, transactionTime, reserve, retry);
            });
        } catch (DuplicateKeyException exception) {
            RiskDecisionVO existing = transaction.execute(status -> findDecision(request.operationId(), digest));
            if (existing != null) return existing;
            throw exception;
        }
    }

    public RiskDecisionVO confirm(String operationId, ConfirmRiskDTO request) {
        return transaction.execute(status -> {
            DecisionRow row = decision(operationId);
            if (row == null) throw new BizException("NOT_FOUND", "Risk decision was not found");
            if (!row.usageReserved()) {
                if (row.decision() == RiskDecision.NEED_REVIEW && request.outcome() == RiskOutcome.POSTED) {
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.CONFLICT, "Independent review is required");
                }
                if (("POSTED".equals(row.reason()) || "REVIEW_APPROVED".equals(row.reason()))
                        && request.outcome() != RiskOutcome.POSTED
                        || "DOWNSTREAM_FAILED".equals(row.reason()) && request.outcome() != RiskOutcome.FAILED) {
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.CONFLICT, "Outcome conflicts with the recorded result");
                }
                return row.view();
            }
            LocalDate day = row.transactionTime().atZone(BUSINESS_ZONE).toLocalDate();
            usageMapper.lock("ACCOUNT", row.accountId(), day);
            usageMapper.lock("CARD", row.cardId(), day);
            if (request.outcome() == RiskOutcome.POSTED) {
                usageMapper.moveReservedToPosted("ACCOUNT", row.accountId(), day, row.amount());
                usageMapper.moveReservedToPosted("CARD", row.cardId(), day, row.amount());
                updateOutcome(operationId, RiskDecision.PASS, "POSTED", false);
            } else if (request.outcome() == RiskOutcome.FAILED) {
                usageMapper.releaseReserved("ACCOUNT", row.accountId(), day, row.amount());
                usageMapper.releaseReserved("CARD", row.cardId(), day, row.amount());
                updateOutcome(operationId, RiskDecision.REJECT, "DOWNSTREAM_FAILED", false);
            } else {
                updateOutcome(operationId, RiskDecision.NEED_REVIEW, "RESULT_UNKNOWN", true);
            }
            return decision(operationId).view();
        });
    }

    public RiskRuleVersionVO publish(PublishRiskRulesDTO request, String actor) {
        return createRule(request, actor, true);
    }

    public RiskRuleVersionVO saveDraft(PublishRiskRulesDTO request, String actor) {
        return createRule(request, actor, false);
    }

    private RiskRuleVersionVO createRule(PublishRiskRulesDTO request, String actor, boolean enable) {
        return transaction.execute(status -> {
            Long previous = ruleMapper.lockHead();
            long next = ruleMapper.nextVersion();
            ruleMapper.insert(next, previous, request, actor, request.changeReason());
            if (enable) ruleMapper.setHead(next);
            audit(null, actor, enable ? "RULE_PUBLISHED" : "RULE_DRAFT_SAVED", "RULE", Long.toString(next), next,
                    request.changeReason(), "SUCCESS");
            return ruleMapper.view(next);
        });
    }

    public RiskRuleVersionVO activate(long versionId, String reason, String actor) {
        return transaction.execute(status -> {
            Long current = ruleMapper.lockHead();
            if (ruleMapper.find(versionId) == null) throw new BizException("NOT_FOUND", "Risk rule version was not found");
            if (current == null || current != versionId) {
                ruleMapper.setHead(versionId);
                audit(null, actor, "RULE_ACTIVATED", "RULE", Long.toString(versionId), versionId, reason, "SUCCESS");
            }
            return ruleMapper.view(versionId);
        });
    }

    public RiskRuleVersionVO rollback(long versionId, String reason, String actor) {
        return transaction.execute(status -> {
            ruleMapper.lockHead();
            RuleRow target = ruleMapper.find(versionId);
            if (target == null) throw new BizException("NOT_FOUND", "Risk rule version was not found");
            long next = ruleMapper.nextVersion();
            String changeReason = "ROLLBACK: " + reason;
            ruleMapper.insert(next, versionId, new PublishRiskRulesDTO(target.accountSingle(), target.accountDaily(),
                    target.accountCount(), target.cardSingle(), target.cardDaily(), target.cardCount(), reason), actor,
                    changeReason.length() <= 256 ? changeReason : reason);
            ruleMapper.setHead(next);
            audit(null, actor, "RULE_ROLLED_BACK", "RULE", Long.toString(next), next, reason, "SUCCESS");
            return ruleMapper.view(next);
        });
    }

    public BlacklistEntryVO addBlacklist(AddBlacklistDTO request, String actor) {
        if (request.activeUntil() != null && !request.activeUntil().isAfter(request.activeFrom())) {
            throw new BizException("VALIDATION_ERROR", "Blacklist activeUntil must be after activeFrom");
        }
        return transaction.execute(status -> {
            UUID entryId = UUID.randomUUID();
            blacklistMapper.insert(entryId, request, actor);
            audit(null, actor, "BLACKLIST_ADDED", request.subjectType().name(), request.subjectId().toString(), null,
                    request.reason(), "SUCCESS");
            return new BlacklistEntryVO(entryId, request.subjectType(), request.subjectId(), request.activeFrom(),
                    request.activeUntil(), null, actor, request.reason());
        });
    }

    public void revokeBlacklist(UUID entryId, String reason, String actor) {
        transaction.executeWithoutResult(status -> {
            int updated = blacklistMapper.revoke(entryId);
            if (updated == 0) throw new BizException("NOT_FOUND", "Blacklist entry was not found or already revoked");
            audit(null, actor, "BLACKLIST_REVOKED", "BLACKLIST", entryId.toString(), null, reason, "SUCCESS");
        });
    }

    private RiskDecision mapDecision(RiskRuleEvaluator.Reason reason, RiskTransactionMode mode) {
        if (mode == RiskTransactionMode.OFFLINE_REPLAY) return RiskDecision.NEED_REVIEW;
        if (reason == RiskRuleEvaluator.Reason.PASS) return RiskDecision.PASS;
        return reason == RiskRuleEvaluator.Reason.DATA_UNAVAILABLE ? RiskDecision.UNAVAILABLE : RiskDecision.REJECT;
    }

    private RiskDecisionVO saveDecision(EvaluateRiskDTO request, String digest, BigDecimal amount, Long version,
            RiskDecision decision, String reason, Instant transactionTime, boolean reserved, boolean retry) {
        if (retry) {
            decisionMapper.replaceUnavailable(request.operationId(), version, decision, reason, reserved);
        } else {
            decisionMapper.insert(request, digest, amount, version, decision, reason, transactionTime, reserved);
        }
        audit(request.operationId(), "risk-engine", "RISK_DECISION", "DECISION", request.operationId(), version,
                reason, decision.name());
        return new RiskDecisionVO(request.operationId(), decision, reason, version == null ? 0 : version,
                transactionTime, reserved);
    }

    private RiskDecisionVO findDecision(String operationId, String digest) {
        DecisionRow row = decision(operationId);
        if (row == null) return null;
        if (!row.requestHash().equals(digest)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "Operation content differs");
        }
        return row.view();
    }

    private DecisionRow decision(String operationId) {
        return decisionMapper.lock(operationId);
    }

    private boolean isBlacklisted(String type, UUID subject, Instant at) {
        return blacklistMapper.contains(type, subject, at);
    }

    private void updateOutcome(String operationId, RiskDecision decision, String reason, boolean reserved) {
        decisionMapper.updateOutcome(operationId, decision, reason, reserved);
        audit(operationId, "risk-engine", "RISK_OUTCOME", "DECISION", operationId, null, reason, decision.name());
    }

    private void audit(String operationId, String actor, String action, String entityType, String entityId,
            Long ruleVersion, String reason, String outcome) {
        auditMapper.insert(operationId, actor, action, entityType, entityId, ruleVersion, reason, outcome,
                org.slf4j.MDC.get("traceId"));
    }

    private BigDecimal parseAmount(String value) {
        try {
            BigDecimal amount = new BigDecimal(value);
            if (amount.signum() <= 0 || amount.scale() > 2) throw new NumberFormatException();
            return amount;
        } catch (NumberFormatException exception) {
            throw new BizException("VALIDATION_ERROR", "Amount must be a positive decimal with at most two places");
        }
    }

    private String digest(EvaluateRiskDTO request) {
        String value = request.operationId() + "|" + request.accountId() + "|" + request.cardId() + "|"
                + request.amount() + "|" + request.mode() + "|" + request.occurredAt();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

}
