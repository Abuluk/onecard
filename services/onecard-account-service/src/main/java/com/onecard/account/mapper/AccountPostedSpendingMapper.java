package com.onecard.account.mapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountPostedSpendingMapper {
    private final JdbcTemplate jdbc;

    public AccountPostedSpendingMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Integer, BigDecimal> totals(UUID accountId, Instant before, List<Integer> days) {
        var columns = new ArrayList<String>(days.size());
        var parameters = new ArrayList<Object>(days.size() + 4);
        for (int day : days) {
            columns.add("COALESCE(SUM(CASE WHEN spending.created_at >= ? THEN spending.net_amount ELSE 0 END), 0)");
            parameters.add(Timestamp.from(before.minus(day, ChronoUnit.DAYS)));
        }
        Timestamp cutoff = Timestamp.from(before);
        parameters.add(cutoff);
        parameters.add(accountId.toString());
        parameters.add(Timestamp.from(before.minus(days.getLast(), ChronoUnit.DAYS)));
        parameters.add(cutoff);
        String sql = "SELECT " + String.join(", ", columns) + """
                 FROM (
                    SELECT j.created_at, GREATEST(j.amount - COALESCE((
                        SELECT SUM(rj.amount) FROM account_operation r
                        JOIN account_journal rj ON rj.operation_id = r.operation_id
                        WHERE r.original_operation_id = j.operation_id AND r.account_id = j.account_id
                          AND rj.operation_type = 'REVERSAL' AND rj.created_at < ?
                    ), 0), 0) AS net_amount
                    FROM account_journal j
                    WHERE j.account_id = ? AND j.created_at >= ? AND j.created_at < ?
                      AND j.operation_type IN ('DEBIT', 'RESERVATION_SETTLEMENT')
                ) spending
                """;
        return jdbc.queryForObject(sql, (rs, row) -> {
            Map<Integer, BigDecimal> totals = new LinkedHashMap<>();
            for (int i = 0; i < days.size(); i++) totals.put(days.get(i), rs.getBigDecimal(i + 1));
            return totals;
        }, parameters.toArray());
    }
}
