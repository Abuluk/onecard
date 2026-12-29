package com.onecard.risk.vo;

import com.onecard.risk.api.dto.RiskRuleVersionVO;
import java.time.Instant;

public record RiskPolicyVO(long versionId, Long previousVersionId, String accountSingle, String accountDaily,
        long accountCount, String cardSingle, String cardDaily, long cardCount, String actorId,
        String reason, Instant createdAt, boolean active) {
    public static RiskPolicyVO from(RiskRuleVersionVO value) {
        return new RiskPolicyVO(value.versionId(), value.previousVersionId(), value.accountSingle().toPlainString(),
                value.accountDaily().toPlainString(), value.accountCount(), value.cardSingle().toPlainString(),
                value.cardDaily().toPlainString(), value.cardCount(), value.actorId(), value.changeReason(),
                value.createdAt(), value.active());
    }
}
