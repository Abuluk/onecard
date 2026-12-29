package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.DecideVoucherApprovalDTO;
import com.onecard.transaction.dto.UpdateVoucherCampaignStatusDTO;
import com.onecard.transaction.dto.VoucherScopeType;
import com.onecard.transaction.mapper.VoucherManagementMapper;
import com.onecard.transaction.vo.VoucherApprovalPageVO;
import com.onecard.transaction.vo.VoucherCampaignPageVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.HashSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VoucherManagementService {
    private final VoucherManagementMapper vouchers;

    public VoucherManagementService(VoucherManagementMapper vouchers) {
        this.vouchers = vouchers;
    }

    @Transactional
    public VoucherCampaignVO create(CreateVoucherCampaignDTO request, String actor) {
        validateScope(request);
        if ("满减券".equals(request.type()) && request.threshold() == null) {
            throw new BizException("VALIDATION_ERROR", "Threshold is required for a discount voucher");
        }
        if (!"满减券".equals(request.type()) && request.threshold() != null) {
            throw new BizException("VALIDATION_ERROR", "Threshold is only valid for a discount voucher");
        }
        if ("次卡券".equals(request.type())) {
            try {
                if (request.value().intValueExact() < 1) {
                    throw new ArithmeticException("count must be positive");
                }
            } catch (ArithmeticException invalidCount) {
                throw new BizException("VALIDATION_ERROR", "Count voucher value must be a positive whole number");
            }
        }
        if (request.validUntil().isBefore(today())) {
            throw new BizException("VALIDATION_ERROR", "Voucher expiration date must not be in the past");
        }
        BigDecimal budget = request.value().multiply(BigDecimal.valueOf(request.quantity()));
        if (budget.precision() - budget.scale() > 17) {
            throw new BizException("VALIDATION_ERROR", "Voucher campaign budget exceeds supported precision");
        }
        VoucherCampaignVO campaign = vouchers.create(request, actor);
        if (!vouchers.matches(campaign.id(), request)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "operationId was already used for a different campaign");
        }
        return campaign;
    }

    private static void validateScope(CreateVoucherCampaignDTO request) {
        if (request.scopeType() == VoucherScopeType.ALL
                && ((request.subjectSource() != null && !request.subjectSource().isBlank())
                        || !request.accountIds().isEmpty())) {
            throw new BizException("VALIDATION_ERROR", "All-account voucher scope cannot include another account filter");
        }
        if (request.scopeType() == VoucherScopeType.SUBJECT_SOURCE
                && (request.subjectSource() == null || request.subjectSource().isBlank()
                        || !request.accountIds().isEmpty())) {
            throw new BizException("VALIDATION_ERROR", "Select one identity source for the voucher scope");
        }
        if (request.scopeType() == VoucherScopeType.ACCOUNT_IDS
                && ((request.subjectSource() != null && !request.subjectSource().isBlank())
                        || request.accountIds().isEmpty()
                        || new HashSet<>(request.accountIds()).size() != request.accountIds().size())) {
            throw new BizException("VALIDATION_ERROR", "Select unique account IDs for the voucher scope");
        }
    }

    @Transactional(readOnly = true)
    public VoucherCampaignPageVO campaigns(int page, int size, String search, String status) {
        if (status != null && !status.isBlank()
                && !List.of("ACTIVE", "PENDING", "DRAFT", "PAUSED").contains(status)) {
            throw new BizException("VALIDATION_ERROR", "Campaign status is invalid");
        }
        return new VoucherCampaignPageVO(vouchers.campaigns(page, size, search, status), page, size,
                vouchers.campaignCount(search, status));
    }

    @Transactional
    public VoucherCampaignVO changeStatus(String campaignId, UpdateVoucherCampaignStatusDTO request, String actor) {
        if (!List.of("ACTIVE", "PAUSED").contains(request.status())) {
            throw new BizException("VALIDATION_ERROR", "Campaign status must be ACTIVE or PAUSED");
        }
        String current = vouchers.campaignStatus(campaignId);
        if (current == null) throw new BizException("VOUCHER_NOT_FOUND", "Voucher campaign was not found");
        if ("PENDING".equals(current)) {
            throw new BizException("VOUCHER_APPROVAL_PENDING", "A pending campaign must be decided through approval");
        }
        if (current.equals(request.status())) return vouchers.campaign(campaignId);
        if ("ACTIVE".equals(request.status()) && vouchers.campaignExpiresOn(campaignId).isBefore(today())) {
            throw new BizException("VOUCHER_EXPIRED", "An expired voucher campaign cannot be activated");
        }
        vouchers.updateCampaignStatus(campaignId, request.status(), actor);
        return vouchers.campaign(campaignId);
    }

    @Transactional(readOnly = true)
    public VoucherApprovalPageVO approvals(int page, int size) {
        return new VoucherApprovalPageVO(vouchers.approvals(page, size), page, size, vouchers.approvalCount());
    }

    @Transactional
    public void decide(String approvalId, DecideVoucherApprovalDTO request, String actor) {
        String current = vouchers.approvalStatus(approvalId);
        if (current == null) throw new BizException("VOUCHER_APPROVAL_NOT_FOUND", "Voucher approval was not found");
        String target = request.approved() ? "APPROVED" : "RETURNED";
        if (current.equals(target)) return;
        if (!"PENDING".equals(current)) {
            throw new BizException("VOUCHER_APPROVAL_ALREADY_DECIDED", "Voucher approval has already been decided");
        }
        String operationApprovalId = vouchers.approvalIdForDecisionOperation(request.operationId());
        if (operationApprovalId != null && !approvalId.equals(operationApprovalId)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "operationId was already used for a different approval");
        }
        String campaignId = vouchers.campaignIdForApproval(approvalId);
        if (request.approved() && vouchers.campaignExpiresOn(campaignId).isBefore(today())) {
            throw new BizException("VOUCHER_EXPIRED", "An expired voucher campaign cannot be approved");
        }
        vouchers.decide(approvalId, request, actor);
        if (!target.equals(vouchers.approvalStatus(approvalId))) {
            throw new BizException("VOUCHER_APPROVAL_ALREADY_DECIDED", "Voucher approval has already been decided");
        }
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai"));
    }
}
