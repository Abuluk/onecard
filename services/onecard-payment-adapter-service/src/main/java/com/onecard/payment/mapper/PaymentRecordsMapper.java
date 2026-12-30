package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.dto.AdminRechargeOrderQuery;
import com.onecard.payment.vo.AdminRechargeOrderVO;
import com.onecard.payment.vo.OwnRechargeRefundVO;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentRecordsMapper {
    private static final String REFUNDS = " FROM payment_refund r JOIN payment_intent p ON p.payment_id = r.payment_id"
            + " WHERE p.account_id = ?";
    private final JdbcTemplate jdbc;

    public PaymentRecordsMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<AdminRechargeOrderVO> orders(AdminRechargeOrderQuery query) {
        Filter filter = filter(query);
        var args = new ArrayList<Object>(filter.args());
        args.add(query.size());
        args.add((long) query.page() * query.size());
        return jdbc.query("""
                SELECT payment_id, account_id, merchant_order_no, channel_id, amount, currency, platform_status,
                       account_status, create_time
                """ + filter.sql() + " ORDER BY create_time DESC, payment_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new AdminRechargeOrderVO(UUID.fromString(rs.getString("payment_id")),
                        UUID.fromString(rs.getString("account_id")), rs.getString("merchant_order_no"),
                        rs.getString("channel_id"), rs.getBigDecimal("amount").toPlainString(), rs.getString("currency"),
                        PaymentPlatformStatus.valueOf(rs.getString("platform_status")),
                        PaymentAccountStatus.valueOf(rs.getString("account_status")),
                        rs.getTimestamp("create_time").toInstant()), args.toArray());
    }

    public long countOrders(AdminRechargeOrderQuery query) {
        Filter filter = filter(query);
        return jdbc.queryForObject("SELECT COUNT(*)" + filter.sql(), Long.class, filter.args().toArray());
    }

    public List<OwnRechargeRefundVO> refunds(UUID accountId, int page, int size) {
        return jdbc.query("""
                SELECT r.refund_id, r.payment_id, p.merchant_order_no, p.channel_id, r.amount, r.currency,
                       r.refund_status, r.account_status, r.create_time, r.update_time
                """ + REFUNDS + " ORDER BY r.create_time DESC, r.refund_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new OwnRechargeRefundVO(UUID.fromString(rs.getString("refund_id")),
                        UUID.fromString(rs.getString("payment_id")), rs.getString("merchant_order_no"),
                        rs.getString("channel_id"), rs.getBigDecimal("amount").toPlainString(), rs.getString("currency"),
                        PaymentRefundStatus.valueOf(rs.getString("refund_status")),
                        PaymentAccountStatus.valueOf(rs.getString("account_status")),
                        rs.getTimestamp("create_time").toInstant(), rs.getTimestamp("update_time").toInstant()),
                accountId.toString(), size, (long) page * size);
    }

    public long countRefunds(UUID accountId) {
        return jdbc.queryForObject("SELECT COUNT(*)" + REFUNDS, Long.class, accountId.toString());
    }

    private static Filter filter(AdminRechargeOrderQuery query) {
        StringBuilder sql = new StringBuilder(" FROM payment_intent WHERE 1 = 1");
        var args = new ArrayList<String>();
        if (query.accountId() != null) {
            sql.append(" AND account_id = ?");
            args.add(query.accountId().toString());
        }
        if (query.status() != null) {
            sql.append(" AND platform_status = ?");
            args.add(query.status().name());
        }
        return new Filter(sql.toString(), args);
    }

    private record Filter(String sql, List<String> args) { }
}
