package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.OfflineTransaction;
import com.onecard.transaction.entity.TransactionDebit;
import org.springframework.stereotype.Service;

@Service
public class TransactionDebitQueryService {
    private final TransactionDebitService online;
    private final OfflineReviewService offline;

    public TransactionDebitQueryService(TransactionDebitService online, OfflineReviewService offline) {
        this.online = online;
        this.offline = offline;
    }

    public TransactionDebitVO get(String operationId) {
        OfflineTransaction accepted = offline.find(operationId);
        if (accepted != null) return toResponse(accepted);

        TransactionDebit current = online.find(operationId);
        if (current != null) return toResponse(current);
        throw new BizException("NOT_FOUND", "Transaction operation was not found");
    }

    private static TransactionDebitVO toResponse(TransactionDebit value) {
        return new TransactionDebitVO(value.operationId(), value.state().name(), value.journalId(),
                value.riskReason(), value.accountReason());
    }

    private static TransactionDebitVO toResponse(OfflineTransaction value) {
        String state = switch (value.state()) {
            case POSTED, RECONCILED -> "COMPLETED";
            case COMPENSATED, REJECTED_RECONCILED -> "COMPENSATED";
            default -> value.state().name();
        };
        return new TransactionDebitVO(value.operationId(), state, null,
                value.riskReason(), null);
    }
}
