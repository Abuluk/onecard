package com.onecard.account.vo;

import com.onecard.account.api.dto.AccountStatus;

public record AccountClosureStateVO(AccountStatus status, int cardCount) { }
