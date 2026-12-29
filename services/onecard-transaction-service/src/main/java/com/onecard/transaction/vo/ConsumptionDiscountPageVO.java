package com.onecard.transaction.vo;

import java.util.List;

public record ConsumptionDiscountPageVO(List<ConsumptionDiscountVO> items, int page, int size, long totalElements) { }
