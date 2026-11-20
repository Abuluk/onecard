package com.onecard.transaction.vo;

import com.onecard.transaction.entity.TransactionDebit;
import java.util.UUID;

public record TransactionDebitVO(String operationId, String state, UUID journalId, String riskReason, String accountReason) {
    public static TransactionDebitVO from(TransactionDebit value) {
        return new TransactionDebitVO(value.operationId(), value.state().name(), value.journalId(),
                value.riskReason(), value.accountReason());
    }
}
