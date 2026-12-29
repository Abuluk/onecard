package com.onecard.account.service;

import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.dto.CreateSubsidyBatchDTO;
import com.onecard.account.dto.DecideSubsidyApprovalDTO;
import com.onecard.account.dto.SubsidyAdminQuery;
import com.onecard.account.dto.SubsidyScopeType;
import com.onecard.account.mapper.SubsidyMapper;
import com.onecard.account.vo.SubsidyBatchPageVO;
import com.onecard.account.vo.SubsidyBatchVO;
import com.onecard.account.vo.SubsidyRecipientPageVO;
import com.onecard.account.vo.SubsidyRecipientVO;
import com.onecard.account.vo.SubsidyScopeVO;
import com.onecard.common.exception.BizException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubsidyGrantService {
    private static final int MAX_RECIPIENTS = 5_000;
    private static final int REQUIRED_APPROVALS = 2;
    private final SubsidyMapper subsidies;
    private final AccountDomainService accounts;

    public SubsidyGrantService(SubsidyMapper subsidies, AccountDomainService accounts) {
        this.subsidies = subsidies;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public List<SubsidyScopeVO> scopes() {
        return subsidies.scopes();
    }

    @Transactional(readOnly = true)
    public SubsidyBatchPageVO list(SubsidyAdminQuery query) {
        return subsidies.page(query.search(), query.page(), query.size());
    }

    @Transactional
    public SubsidyBatchVO create(CreateSubsidyBatchDTO request, String actor) {
        validateScopeRequest(request);
        SubsidyBatchVO existing = subsidies.findByOperationId(request.operationId());
        if (existing != null) return existingBatchOrConflict(existing, request);

        String scopeValue;
        List<UUID> accountIds;
        if (request.scopeType() == SubsidyScopeType.SUBJECT_SOURCE) {
            scopeValue = request.subjectSource().trim();
            accountIds = subsidies.activeAccountsBySource(scopeValue, MAX_RECIPIENTS + 1);
            if (accountIds.size() > MAX_RECIPIENTS) {
                throw new BizException("SUBSIDY_SCOPE_TOO_LARGE", "The selected account scope exceeds the batch limit");
            }
        } else {
            scopeValue = "ACCOUNT_IDS";
            if (new HashSet<>(request.accountIds()).size() != request.accountIds().size()) {
                throw new BizException("VALIDATION_ERROR", "Subsidy account IDs must be unique");
            }
            accountIds = subsidies.activeAccounts(request.accountIds());
            if (accountIds.size() != request.accountIds().size()) {
                throw new BizException("SUBSIDY_ACCOUNT_UNAVAILABLE",
                        "Every selected subsidy account must exist and be active");
            }
        }
        if (accountIds.isEmpty()) {
            throw new BizException("SUBSIDY_SCOPE_EMPTY", "The selected subsidy scope has no active accounts");
        }
        BigDecimal totalAmount = request.amountPerRecipient().multiply(BigDecimal.valueOf(accountIds.size()));
        if (totalAmount.precision() - totalAmount.scale() > 17) {
            throw new BizException("VALIDATION_ERROR", "The subsidy batch amount exceeds supported precision");
        }

        UUID batchId = UUID.randomUUID();
        try {
            subsidies.create(batchId, request, scopeValue, actor, accountIds, totalAmount);
        } catch (DuplicateKeyException conflict) {
            SubsidyBatchVO repeated = subsidies.findByOperationId(request.operationId());
            if (repeated == null) throw conflict;
            return existingBatchOrConflict(repeated, request);
        }
        subsidies.audit(request.operationId().toString(), actor, "SUBSIDY_BATCH_CREATED", batchId,
                request.reason().trim());
        return subsidies.findById(batchId);
    }

    @Transactional(readOnly = true)
    public SubsidyRecipientPageVO recipients(UUID batchId, int page, int size) {
        requireBatch(batchId);
        return subsidies.recipients(batchId, page, size);
    }

    @Transactional
    public SubsidyBatchVO decide(UUID batchId, DecideSubsidyApprovalDTO request, String actor) {
        SubsidyBatchVO batch = subsidies.findByIdForUpdate(batchId);
        if (batch == null) throw new BizException("NOT_FOUND", "Subsidy batch was not found");

        SubsidyMapper.Approval sameOperation = subsidies.findApprovalByOperation(request.operationId());
        if (sameOperation != null) {
            if (sameOperation.batchId().equals(batchId) && sameOperation.subject().equals(actor)
                    && sameOperation.decision().equals(request.decision().name())
                    && sameOperation.comment().equals(request.comment().trim())) {
                return subsidies.findById(batchId);
            }
            throw new BizException("IDEMPOTENCY_CONFLICT", "Subsidy approval operation was already used");
        }

        SubsidyMapper.Approval priorByActor = subsidies.findApprovalBySubject(batchId, actor);
        if (priorByActor != null) {
            throw new BizException("SUBSIDY_APPROVER_ALREADY_DECIDED", "An administrator may decide each batch once");
        }
        if (!"PENDING_APPROVAL".equals(batch.status())) {
            throw new BizException("SUBSIDY_BATCH_NOT_PENDING", "Only a pending subsidy batch can be approved");
        }

        String decision = request.decision().name();
        String comment = request.comment().trim();
        subsidies.addApproval(batchId, request.operationId(), actor, decision, comment);
        if (request.decision() == DecideSubsidyApprovalDTO.Decision.REJECT) {
            subsidies.updateStatus(batchId, "REJECTED");
        } else if (subsidies.approvedCount(batchId) == REQUIRED_APPROVALS) {
            subsidies.updateStatus(batchId, "APPROVED");
        }
        subsidies.audit(request.operationId().toString(), actor, "SUBSIDY_BATCH_" + decision, batchId, comment);
        return subsidies.findById(batchId);
    }

    @Transactional
    public SubsidyRecipientVO disburse(UUID batchId, UUID accountId, String actor) {
        SubsidyBatchVO batch = subsidies.findByIdForUpdate(batchId);
        if (batch == null) throw new BizException("NOT_FOUND", "Subsidy batch was not found");
        SubsidyRecipientVO recipient = subsidies.recipientForUpdate(batchId, accountId);
        if (recipient == null) throw new BizException("NOT_FOUND", "Subsidy recipient was not found");
        if ("ISSUED".equals(recipient.status())) return recipient;
        if (!"APPROVED".equals(batch.status()) && !"PARTIALLY_ISSUED".equals(batch.status())) {
            throw new BizException("SUBSIDY_BATCH_NOT_APPROVED", "The subsidy batch requires two approvals before disbursement");
        }

        String operationId = SubsidyMapper.recipientOperationId(batchId, accountId);
        String sourceRef = batchId + ":" + accountId;
        var operation = accounts.credit(new CreditFundsDTO(operationId, accountId, recipient.amount(), CurrencyCode.CNY,
                "SUBSIDY_GRANT", sourceRef), actor);
        if (operation.journalId() == null) {
            throw new BizException("SUBSIDY_GRANT_UNRESOLVED", "The subsidy credit has no confirmed account journal");
        }
        subsidies.markIssued(batchId, accountId, operation.journalId());
        int issuedCount = subsidies.issuedCount(batchId);
        subsidies.updateStatus(batchId, issuedCount == batch.recipientCount() ? "ISSUED" : "PARTIALLY_ISSUED");
        subsidies.audit(operationId, actor, "SUBSIDY_RECIPIENT_CREDITED", batchId,
                "Subsidy recipient account credit");
        return subsidies.recipient(batchId, accountId);
    }

    private SubsidyBatchVO requireBatch(UUID batchId) {
        SubsidyBatchVO batch = subsidies.findById(batchId);
        if (batch == null) throw new BizException("NOT_FOUND", "Subsidy batch was not found");
        return batch;
    }

    private SubsidyBatchVO existingBatchOrConflict(SubsidyBatchVO existing, CreateSubsidyBatchDTO request) {
        String expectedScopeValue = request.scopeType() == SubsidyScopeType.SUBJECT_SOURCE
                ? request.subjectSource().trim() : "ACCOUNT_IDS";
        boolean matches = existing.name().equals(request.name().trim())
                && existing.department().equals(request.department().trim())
                && existing.scopeType() == request.scopeType()
                && existing.scopeValue().equals(expectedScopeValue)
                && new BigDecimal(existing.amountPerRecipient()).compareTo(request.amountPerRecipient()) == 0
                && request.reason().trim().equals(subsidies.batchReason(existing.batchId()));
        if (matches && request.scopeType() == SubsidyScopeType.ACCOUNT_IDS) {
            List<UUID> existingAccounts = subsidies.recipientAccountIds(existing.batchId());
            List<UUID> requestedAccounts = new ArrayList<>(request.accountIds());
            requestedAccounts.sort(UUID::compareTo);
            matches = existingAccounts.equals(requestedAccounts);
        }
        if (!matches) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Subsidy operation ID was already used for another batch");
        }
        return existing;
    }

    private static void validateScopeRequest(CreateSubsidyBatchDTO request) {
        if (request.scopeType() == SubsidyScopeType.SUBJECT_SOURCE
                && (request.subjectSource() == null || request.subjectSource().isBlank() || !request.accountIds().isEmpty())) {
            throw new BizException("VALIDATION_ERROR", "Select one active account source for the subsidy batch");
        }
        if (request.scopeType() == SubsidyScopeType.ACCOUNT_IDS
                && (request.subjectSource() != null && !request.subjectSource().isBlank()
                        || request.accountIds().isEmpty())) {
            throw new BizException("VALIDATION_ERROR", "Select one or more accounts for the subsidy batch");
        }
    }
}
