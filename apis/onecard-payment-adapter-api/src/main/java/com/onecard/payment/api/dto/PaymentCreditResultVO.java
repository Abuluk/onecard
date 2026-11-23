package com.onecard.payment.api.dto;

import java.util.UUID;

public record PaymentCreditResultVO(String operationId, String state, UUID accountJournalId, String transactionState) {
}
