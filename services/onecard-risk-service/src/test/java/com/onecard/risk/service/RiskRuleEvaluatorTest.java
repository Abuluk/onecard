package com.onecard.risk.service;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RiskRuleEvaluatorTest {

    private final RiskRuleEvaluator evaluator = new RiskRuleEvaluator();
    private final RiskRuleEvaluator.Limits limits = new RiskRuleEvaluator.Limits(
            new BigDecimal("50.00"), new BigDecimal("100.00"), 3);

    @Test
    void permitsAmountsAndCountsAtTheirLimits() {
        assertEquals(RiskRuleEvaluator.Reason.PASS, evaluator.evaluate(limits, limits,
                new BigDecimal("50.00"), usage("50.00", 2, false), usage("25.00", 1, false)));
    }

    @Test
    void rejectsSingleAndCumulativeAmountAboveTheLimit() {
        assertEquals(RiskRuleEvaluator.Reason.SINGLE_AMOUNT_LIMIT, evaluator.evaluate(limits, limits,
                new BigDecimal("50.01"), usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_AMOUNT_LIMIT, evaluator.evaluate(limits, limits,
                new BigDecimal("50.00"), usage("50.01", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_AMOUNT_LIMIT, evaluator.evaluate(limits, limits,
                new BigDecimal("50.00"), usage("0", 0, false), usage("50.01", 0, false)));
    }

    @Test
    void rejectsEitherSubjectAtDailyCountLimit() {
        assertEquals(RiskRuleEvaluator.Reason.DAILY_COUNT_LIMIT, evaluator.evaluate(limits, limits,
                BigDecimal.ONE, usage("0", 3, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_COUNT_LIMIT, evaluator.evaluate(limits, limits,
                BigDecimal.ONE, usage("0", 0, false), usage("0", 3, false)));
    }

    @Test
    void blacklistTakesPrecedenceOverLimits() {
        assertEquals(RiskRuleEvaluator.Reason.BLACKLISTED, evaluator.evaluate(limits, limits,
                new BigDecimal("100"), usage("0", 0, false), usage("0", 0, true)));
    }

    @Test
    void appliesAccountAndCardLimitsIndependently() {
        RiskRuleEvaluator.Limits cardLimits = new RiskRuleEvaluator.Limits(
                new BigDecimal("10.00"), new BigDecimal("20.00"), 1);
        assertEquals(RiskRuleEvaluator.Reason.SINGLE_AMOUNT_LIMIT, evaluator.evaluate(limits, cardLimits,
                new BigDecimal("10.01"), usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_COUNT_LIMIT, evaluator.evaluate(limits, cardLimits,
                BigDecimal.ONE, usage("0", 0, false), usage("0", 1, false)));
    }

    @Test
    void missingOrInvalidInputsNeverPass() {
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(null, limits,
                BigDecimal.ONE, usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(limits, limits,
                BigDecimal.ONE, null, usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(limits, limits,
                BigDecimal.ZERO, usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(limits, limits,
                BigDecimal.ONE, usage("-1", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(limits, limits,
                BigDecimal.ONE, usage("0", -1, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(limits, limits,
                new BigDecimal("1.001"), usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DATA_UNAVAILABLE, evaluator.evaluate(
                new RiskRuleEvaluator.Limits(null, BigDecimal.TEN, 3), limits, BigDecimal.ONE,
                usage("0", 0, false), usage("0", 0, false)));
    }

    @Test
    void zeroDailyLimitDoesNotMeanUnlimited() {
        assertEquals(RiskRuleEvaluator.Reason.SINGLE_AMOUNT_LIMIT, evaluator.evaluate(
                new RiskRuleEvaluator.Limits(BigDecimal.ZERO, BigDecimal.TEN, 1), limits, BigDecimal.ONE,
                usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_AMOUNT_LIMIT, evaluator.evaluate(
                new RiskRuleEvaluator.Limits(BigDecimal.TEN, BigDecimal.ZERO, 1), limits, BigDecimal.ONE,
                usage("0", 0, false), usage("0", 0, false)));
        assertEquals(RiskRuleEvaluator.Reason.DAILY_COUNT_LIMIT, evaluator.evaluate(
                new RiskRuleEvaluator.Limits(BigDecimal.TEN, BigDecimal.TEN, 0), limits, BigDecimal.ONE,
                usage("0", 0, false), usage("0", 0, false)));
    }

    private RiskRuleEvaluator.Usage usage(String amount, long count, boolean blacklisted) {
        return new RiskRuleEvaluator.Usage(new BigDecimal(amount), count, blacklisted);
    }
}
