package com.onecard.risk.vo;

import java.util.List;

public record RiskPageVO<T>(List<T> items, int page, int size, long totalElements) { }
