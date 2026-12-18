package com.onecard.transaction.service;

import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.vo.TransactionHistoryItemVO;
import com.onecard.transaction.vo.TransactionHistoryPageVO;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class TransactionHistoryService {
    private final TransactionDebitMapper mapper;

    public TransactionHistoryService(TransactionDebitMapper mapper) {
        this.mapper = mapper;
    }

    public TransactionHistoryPageVO listCompletedForAccount(UUID accountId, int page, int size) {
        long offset = (long) page * size;
        var items = mapper.findCompletedByAccount(accountId, size, offset).stream()
                .map(TransactionHistoryService::toView)
                .toList();
        return new TransactionHistoryPageVO(items, page, size, mapper.countCompletedByAccount(accountId));
    }

    private static TransactionHistoryItemVO toView(TransactionDebit debit) {
        return new TransactionHistoryItemVO(debit.operationId(), debit.occurredAt(), debit.sourceType(),
                debit.amount().toPlainString(), debit.currency().name(), debit.state().name());
    }
}
