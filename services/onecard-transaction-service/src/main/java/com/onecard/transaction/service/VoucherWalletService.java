package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.dto.ClaimVoucherDTO;
import com.onecard.transaction.entity.VoucherClaimRecord;
import com.onecard.transaction.mapper.VoucherLifecycleMapper;
import com.onecard.transaction.vo.VoucherCampaignPageVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import com.onecard.transaction.vo.VoucherClaimPageVO;
import com.onecard.transaction.vo.VoucherClaimVO;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VoucherWalletService {
    private static final int MAX_PAGE_SIZE = 100;
    private final VoucherLifecycleMapper vouchers;
    private final AccountServiceClient accounts;

    public VoucherWalletService(VoucherLifecycleMapper vouchers, AccountServiceClient accounts) {
        this.vouchers = vouchers;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public VoucherCampaignPageVO claimable(UUID accountId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BizException("VALIDATION_ERROR", "Voucher campaign page is invalid");
        }
        AccountVO account = requireActiveAccount(accountId);
        var items = vouchers.claimableCampaigns(accountId, account.subjectSource(), size, (long) page * size);
        return new VoucherCampaignPageVO(items, page, size, vouchers.claimableCampaignCount(accountId,
                account.subjectSource()));
    }

    @Transactional(readOnly = true)
    public VoucherClaimPageVO claims(UUID accountId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BizException("VALIDATION_ERROR", "Voucher claim page is invalid");
        }
        requireActiveAccount(accountId);
        return vouchers.claims(accountId, page, size);
    }

    @Transactional(readOnly = true)
    public VoucherRedemptionPageVO redemptions(UUID accountId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BizException("VALIDATION_ERROR", "Voucher redemption page is invalid");
        }
        requireActiveAccount(accountId);
        return vouchers.redemptions(accountId, page, size);
    }

    @Transactional
    public VoucherClaimVO claim(UUID accountId, String campaignId, ClaimVoucherDTO request) {
        requireActiveAccount(accountId);
        VoucherClaimRecord byOperation = vouchers.claimByOperation(request.operationId());
        if (byOperation != null) return requireMatchingClaim(byOperation, accountId, campaignId);

        VoucherLifecycleMapper.CampaignClaimData campaign = vouchers.campaignForUpdate(campaignId);
        if (campaign == null) throw new BizException("VOUCHER_NOT_FOUND", "Voucher campaign was not found");
        if (!"ACTIVE".equals(campaign.status())) {
            throw new BizException("VOUCHER_NOT_CLAIMABLE", "Voucher campaign is not active");
        }
        if (campaign.expiresOn().isBefore(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")))) {
            throw new BizException("VOUCHER_EXPIRED", "Voucher campaign has expired");
        }
        AccountVO account = requireActiveAccount(accountId);
        if ("SUBJECT_SOURCE".equals(campaign.scopeType())
                && !campaign.scopeValue().equals(account.subjectSource())) {
            throw new BizException("VOUCHER_SCOPE_DENIED", "The account is outside the voucher campaign scope");
        }
        if ("ACCOUNT_IDS".equals(campaign.scopeType()) && !vouchers.targetAccountAllowed(campaignId, accountId)) {
            throw new BizException("VOUCHER_SCOPE_DENIED", "The account is outside the voucher campaign scope");
        }
        if ("ALL".equals(campaign.scopeType()) == false
                && !"SUBJECT_SOURCE".equals(campaign.scopeType())
                && !"ACCOUNT_IDS".equals(campaign.scopeType())) {
            throw new BizException("VOUCHER_SCOPE_INVALID", "Voucher campaign scope is invalid");
        }

        VoucherClaimRecord existingClaim = vouchers.claimByCampaignAccountForUpdate(campaignId, accountId);
        if (existingClaim != null) return existingClaimVO(existingClaim);
        if (campaign.claimedCount() >= campaign.quota()) {
            throw new BizException("VOUCHER_QUOTA_EXHAUSTED", "Voucher campaign quota has been exhausted");
        }
        int remainingUses = "次卡券".equals(campaign.type()) ? integerCount(campaign.value())
                : "满减券".equals(campaign.type()) ? 1 : 0;
        BigDecimal remainingAmount = "次卡券".equals(campaign.type()) ? BigDecimal.ZERO : campaign.value();
        vouchers.claim(UUID.randomUUID(), request.operationId(), campaign, accountId, remainingAmount, remainingUses);
        VoucherClaimRecord created = vouchers.claimByOperation(request.operationId());
        if (created == null) throw new BizException("VOUCHER_CLAIM_UNRESOLVED", "Voucher claim was not persisted");
        return existingClaimVO(created);
    }

    private AccountVO requireActiveAccount(UUID accountId) {
        Result<AccountVO> result = accounts.getAccount(accountId);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw new BizException("ACCOUNT_UNAVAILABLE", "Account service did not return the voucher owner account");
        }
        if (result.data().status() != AccountStatus.ACTIVE) {
            throw new BizException("ACCOUNT_NOT_ACTIVE", "Only active accounts can claim vouchers");
        }
        return result.data();
    }

    private VoucherClaimVO requireMatchingClaim(VoucherClaimRecord claim, UUID accountId, String campaignId) {
        if (!claim.accountId().equals(accountId) || !claim.campaignId().equals(campaignId)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Voucher claim operation was already used");
        }
        return existingClaimVO(claim);
    }

    private static VoucherClaimVO existingClaimVO(VoucherClaimRecord claim) {
        String faceValue = "满减券".equals(claim.type())
                ? "满 ¥" + amount(claim.threshold()) + " 减 ¥" + amount(claim.value())
                : "次卡券".equals(claim.type()) ? amount(claim.value()) + " 次" : "¥" + amount(claim.value());
        return new VoucherClaimVO(claim.claimId(), claim.campaignId(), claim.campaignName(), claim.type(), faceValue,
                claim.scene(), amount(claim.remainingAmount()), claim.remainingUses(), claim.expiresOn().toString(),
                claim.claimStatus(), claim.claimedAt());
    }

    private static int integerCount(BigDecimal value) {
        try {
            return value.intValueExact();
        } catch (ArithmeticException invalidCount) {
            throw new BizException("VOUCHER_VALUE_INVALID", "Count voucher value must be a whole number");
        }
    }

    private static String amount(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2).toPlainString();
    }
}
