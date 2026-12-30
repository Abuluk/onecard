package com.onecard.account.vo;

import java.time.Instant;

public record SelfServiceHandlingEntryVO(String action, String actor, String note, Instant createdAt) { }
