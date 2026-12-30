package com.onecard.account.vo;

import java.util.UUID;

public record AdminSelfServiceRequestVO(UUID accountId, SelfServiceRequestVO request) { }
