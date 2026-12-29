package com.onecard.risk.service;

import com.onecard.risk.dto.RiskPageQuery;
import com.onecard.risk.mapper.RiskBlacklistMapper;
import com.onecard.risk.mapper.RiskRuleMapper;
import com.onecard.risk.mapper.RiskUsageMapper;
import com.onecard.risk.vo.RiskBlacklistEntryVO;
import com.onecard.risk.vo.RiskPageVO;
import com.onecard.risk.vo.RiskPolicyVO;
import com.onecard.risk.vo.SpendingLimitsVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class RiskPortalQueryService {
    private final RiskRuleMapper rules;
    private final RiskUsageMapper usage;
    private final RiskBlacklistMapper blacklist;

    public RiskPortalQueryService(RiskRuleMapper rules, RiskUsageMapper usage, RiskBlacklistMapper blacklist) {
        this.rules = rules;
        this.usage = usage;
        this.blacklist = blacklist;
    }

    public SpendingLimitsVO limits(UUID accountId) {
        var rule = rules.current();
        if (rule == null) return null;
        LocalDate day = LocalDate.now(RiskDecisionService.BUSINESS_ZONE);
        var window = usage.accountSnapshot(accountId, day);
        BigDecimal remaining = rule.accountDaily().subtract(window.totalAmount()).max(BigDecimal.ZERO);
        return new SpendingLimitsVO(rule.versionId(), day, rule.accountSingle().toPlainString(),
                rule.accountDaily().toPlainString(), rule.cardSingle().toPlainString(), rule.cardDaily().toPlainString(),
                window.postedAmount().toPlainString(), window.reservedAmount().toPlainString(), remaining.toPlainString());
    }

    public RiskPageVO<RiskPolicyVO> rules(RiskPageQuery query) {
        return new RiskPageVO<>(rules.list(query.size(), query.page() * query.size()).stream()
                .map(RiskPolicyVO::from).toList(), query.page(), query.size(), rules.count());
    }

    public RiskPageVO<RiskBlacklistEntryVO> blacklist(RiskPageQuery query, UUID subjectId) {
        Instant now = Instant.now();
        return new RiskPageVO<>(blacklist.list(subjectId, query.size(), query.page() * query.size()).stream()
                .map(value -> RiskBlacklistEntryVO.from(value, now)).toList(),
                query.page(), query.size(), blacklist.count(subjectId));
    }
}
