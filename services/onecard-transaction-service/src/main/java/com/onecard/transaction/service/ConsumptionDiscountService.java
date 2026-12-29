package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.common.exception.BizException;
import com.onecard.transaction.dto.ChangeConsumptionDiscountStatusDTO;
import com.onecard.transaction.dto.ConsumptionDiscountPageQuery;
import com.onecard.transaction.dto.PublishConsumptionDiscountDTO;
import com.onecard.transaction.entity.ConsumptionDiscountQuote;
import com.onecard.transaction.entity.ConsumptionDiscountRule;
import com.onecard.transaction.mapper.ConsumptionDiscountMapper;
import com.onecard.transaction.vo.ConsumptionDiscountPageVO;
import com.onecard.transaction.vo.ConsumptionDiscountVO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsumptionDiscountService {
    private static final BigDecimal MINIMUM_PAYABLE = new BigDecimal("0.01");
    private final ConsumptionDiscountMapper mapper;
    private final AccountServiceClient accounts;

    public ConsumptionDiscountService(ConsumptionDiscountMapper mapper, AccountServiceClient accounts) {
        this.mapper = mapper;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public ConsumptionDiscountPageVO list(ConsumptionDiscountPageQuery query) {
        Instant now = Instant.now();
        var items = mapper.list(query.size(), query.page() * query.size()).stream()
                .map(rule -> ConsumptionDiscountVO.from(rule, now)).toList();
        return new ConsumptionDiscountPageVO(items, query.page(), query.size(), mapper.count());
    }

    @Transactional
    public ConsumptionDiscountVO publish(PublishConsumptionDiscountDTO request, String actor) {
        return create(request, actor, true);
    }

    @Transactional
    public ConsumptionDiscountVO saveDraft(PublishConsumptionDiscountDTO request, String actor) {
        return create(request, actor, false);
    }

    private ConsumptionDiscountVO create(PublishConsumptionDiscountDTO request, String actor, boolean enable) {
        Instant start = request.startsAt().truncatedTo(ChronoUnit.MICROS);
        Instant end = request.endsAt() == null ? null : request.endsAt().truncatedTo(ChronoUnit.MICROS);
        String name = request.name().strip();
        if ((request.payPercent() == null) == (request.reductionAmount() == null)
                || (request.reductionAmount() != null || request.windowDays() != null) && request.minimumSpend() == null) {
            throw new BizException("DISCOUNT_CONDITION_INVALID", "Choose one benefit and specify the applicable spending threshold");
        }
        mapper.lockRuleChanges();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        ConsumptionDiscountRule existing = mapper.findRule(request.operationId());
        if (existing != null) {
            if (!existing.name().equals(name) || !existing.createdBy().equals(actor)
                    || !sameMoney(existing.payPercent(), request.payPercent()) || existing.exclusive() != request.exclusive()
                    || !sameMoney(existing.reductionAmount(), request.reductionAmount())
                    || !sameMoney(existing.minimumSpend(), request.minimumSpend())
                    || !Objects.equals(existing.windowDays(), request.windowDays())
                    || !existing.startsAt().equals(start) || !Objects.equals(existing.endsAt(), end)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Discount operation has already been used");
            }
            return ConsumptionDiscountVO.from(existing, now);
        }
        if (end != null && (!end.isAfter(start) || !end.isAfter(now))) {
            throw new BizException("DISCOUNT_INTERVAL_INVALID", "Discount end must be later than its start and publication");
        }
        if (enable && request.exclusive() && mapper.hasExclusiveOverlap(start, end, now)) {
            throw new BizException("DISCOUNT_EXCLUSIVE_CONFLICT", "Exclusive discount intervals must not overlap");
        }
        ConsumptionDiscountRule rule = new ConsumptionDiscountRule(request.operationId(), name, request.payPercent(),
                request.exclusive(), start, end, now, actor, enable ? null : now,
                request.reductionAmount(), request.minimumSpend(), request.windowDays());
        mapper.insertRule(rule);
        if (enable) mapper.recordStatusChange("publish:" + rule.id(), rule.id(), true, actor, now);
        return ConsumptionDiscountVO.from(rule, now);
    }

    @Transactional
    public void retire(UUID id, String actor) {
        mapper.lockRuleChanges();
        var rule = requireRule(id);
        if (rule.retiredAt() == null) applyStatus(rule, false, "retire:" + UUID.randomUUID(), actor);
    }

    @Transactional
    public ConsumptionDiscountVO changeStatus(UUID id, ChangeConsumptionDiscountStatusDTO request, String actor) {
        mapper.lockRuleChanges();
        var rule = requireRule(id);
        String operationId = request.operationId().toString();
        var existing = mapper.findStatusChange(operationId);
        if (existing != null) {
            if (!existing.ruleId().equals(id) || existing.enabled() != request.enabled() || !existing.actor().equals(actor)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Discount status operation has already been used");
            }
            return ConsumptionDiscountVO.from(rule, Instant.now());
        }
        applyStatus(rule, request.enabled(), operationId, actor);
        return ConsumptionDiscountVO.from(requireRule(id), Instant.now());
    }

    private void applyStatus(ConsumptionDiscountRule rule, boolean enable, String operationId, String actor) {
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant previous = mapper.lastStatusChange(rule.id());
        if (previous != null && !at.isAfter(previous)) at = previous.plus(1, ChronoUnit.MICROS);
        if (enable && rule.endsAt() != null && !rule.endsAt().isAfter(at)) {
            throw new BizException("DISCOUNT_INTERVAL_INVALID", "Expired discount rules cannot be enabled");
        }
        if (enable && rule.retiredAt() != null && rule.exclusive()
                && mapper.hasExclusiveOverlap(rule.startsAt(), rule.endsAt(), at)) {
            throw new BizException("DISCOUNT_EXCLUSIVE_CONFLICT", "Exclusive discount intervals must not overlap");
        }
        mapper.recordStatusChange(operationId, rule.id(), enable, actor, at);
        if (enable != (rule.retiredAt() == null)) mapper.updateStatus(rule.id(), actor, enable ? null : at);
    }

    private ConsumptionDiscountRule requireRule(UUID id) {
        var rule = mapper.findRule(id);
        if (rule == null) throw new BizException("NOT_FOUND", "Discount rule was not found");
        return rule;
    }

    public ConsumptionDiscountQuote quote(String operationId, UUID accountId, Instant occurredAt, BigDecimal originalAmount,
            boolean transactionExists) {
        ConsumptionDiscountQuote existing = mapper.findQuote(operationId);
        if (existing != null) return verify(existing, originalAmount);
        if (transactionExists) return new ConsumptionDiscountQuote(operationId, originalAmount, originalAmount, null);

        BigDecimal original;
        try {
            original = originalAmount.setScale(2, RoundingMode.UNNECESSARY);
            if (original.signum() <= 0 || original.precision() > 19) throw new ArithmeticException();
        } catch (ArithmeticException invalidAmount) {
            throw new BizException("VALIDATION_ERROR", "Purchase amount must be positive and use at most two decimal places");
        }
        ConsumptionDiscountQuote calculated = selectQuote(operationId, accountId, occurredAt, original);
        try {
            mapper.insertQuote(calculated);
        } catch (DuplicateKeyException race) {
            return verify(Objects.requireNonNull(mapper.findQuote(operationId)), original);
        }
        return calculated;
    }

    private ConsumptionDiscountQuote selectQuote(String operationId, UUID accountId, Instant occurredAt, BigDecimal original) {
        var candidates = mapper.activeAt(occurredAt).stream()
                .filter(rule -> rule.windowDays() != null || meetsThreshold(rule, original)).toList();
        // The exclusive rule is first. If it already qualifies, ordinary rules do not need spending history.
        if (!candidates.isEmpty() && candidates.getFirst().exclusive() && candidates.getFirst().windowDays() == null) {
            var exclusive = candidates.getFirst();
            return new ConsumptionDiscountQuote(operationId, original, payable(exclusive, original), exclusive.id());
        }
        List<Integer> days = candidates.stream().map(ConsumptionDiscountRule::windowDays).filter(Objects::nonNull)
                .distinct().sorted().toList();
        Map<Integer, BigDecimal> history = days.isEmpty() ? Map.of() : spending(accountId, occurredAt, days);
        BigDecimal best = original;
        UUID ruleId = null;
        for (var rule : candidates) {
            if (rule.windowDays() != null && !meetsThreshold(rule, history.get(rule.windowDays()))) continue;
            BigDecimal payable = payable(rule, original);
            if (rule.exclusive()) return new ConsumptionDiscountQuote(operationId, original, payable, rule.id());
            if (ruleId == null || payable.compareTo(best) < 0) {
                best = payable;
                ruleId = rule.id();
            }
        }
        return new ConsumptionDiscountQuote(operationId, original, best, ruleId);
    }

    private Map<Integer, BigDecimal> spending(UUID accountId, Instant before, List<Integer> days) {
        var result = accounts.getPostedSpending(accountId, new AccountPostedSpendingQuery(before, days));
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null
                || !accountId.equals(result.data().accountId()) || result.data().amountsByDays() == null
                || days.stream().anyMatch(day -> {
                    BigDecimal total = result.data().amountsByDays().get(day);
                    return total == null || total.signum() < 0;
                })) {
            throw new BizException("DISCOUNT_SPENDING_UNAVAILABLE", "Could not confirm posted spending for this discount");
        }
        return result.data().amountsByDays();
    }

    private static boolean meetsThreshold(ConsumptionDiscountRule rule, BigDecimal spending) {
        return rule.minimumSpend() == null || spending.compareTo(rule.minimumSpend()) >= 0;
    }

    private static BigDecimal payable(ConsumptionDiscountRule rule, BigDecimal original) {
        BigDecimal discounted = rule.reductionAmount() == null
                ? original.multiply(rule.payPercent()).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
                : original.subtract(rule.reductionAmount());
        return discounted.max(MINIMUM_PAYABLE);
    }

    private static boolean sameMoney(BigDecimal first, BigDecimal second) {
        return first == null ? second == null : second != null && first.compareTo(second) == 0;
    }

    private static ConsumptionDiscountQuote verify(ConsumptionDiscountQuote quote, BigDecimal originalAmount) {
        if (quote.originalAmount().compareTo(originalAmount) != 0) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Original purchase amount changed");
        }
        return quote;
    }
}
