package com.onecard.transaction.api.dto;

import java.util.UUID;

public record TransactionCreditVO(String operationId, String state, UUID journalId, String accountReason) {
}
