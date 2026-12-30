package com.onecard.payment.service;

import com.onecard.payment.dto.AdminRechargeOrderQuery;
import com.onecard.payment.mapper.PaymentRecordsMapper;
import com.onecard.payment.vo.AdminRechargeOrderVO;
import com.onecard.payment.vo.OwnRechargeRefundVO;
import com.onecard.payment.vo.PaymentRecordPageVO;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentRecordsService {
    private final PaymentRecordsMapper records;

    public PaymentRecordsService(PaymentRecordsMapper records) {
        this.records = records;
    }

    @Transactional(readOnly = true)
    public PaymentRecordPageVO<AdminRechargeOrderVO> orders(AdminRechargeOrderQuery query) {
        return new PaymentRecordPageVO<>(records.orders(query), query.page(), query.size(), records.countOrders(query));
    }

    @Transactional(readOnly = true)
    public PaymentRecordPageVO<OwnRechargeRefundVO> refunds(UUID accountId, int page, int size) {
        return new PaymentRecordPageVO<>(records.refunds(accountId, page, size), page, size,
                records.countRefunds(accountId));
    }
}
