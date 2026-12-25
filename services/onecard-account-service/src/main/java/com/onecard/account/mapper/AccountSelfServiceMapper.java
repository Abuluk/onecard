package com.onecard.account.mapper;

import com.onecard.account.dto.CreateSelfServiceRequestDTO;
import com.onecard.account.dto.SelfServiceRequestType;
import com.onecard.account.vo.SelfServiceRequestVO;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountSelfServiceMapper {
    private final JdbcTemplate jdbc;

    public AccountSelfServiceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public SelfServiceRequestVO create(UUID accountId, CreateSelfServiceRequestDTO request) {
        UUID requestId = UUID.randomUUID();
        String status = "RECEIVED";
        jdbc.update("INSERT INTO account_self_service_request "
                        + "(request_id, account_id, operation_id, request_type, detail, status, pickup_location, pickup_date) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE operation_id = operation_id",
                requestId.toString(), accountId.toString(), request.operationId().toString(), request.requestType().name(),
                request.detail(), status, request.pickupLocation(), request.pickupDate());
        return findByOperation(accountId, request.operationId());
    }

    public SelfServiceRequestVO findByOperation(UUID accountId, UUID operationId) {
        return jdbc.queryForObject("SELECT request_id, request_type, detail, status, pickup_location, pickup_date, create_time "
                        + "FROM account_self_service_request WHERE account_id = ? AND operation_id = ?",
                (rs, row) -> new SelfServiceRequestVO(UUID.fromString(rs.getString("request_id")),
                        SelfServiceRequestType.valueOf(rs.getString("request_type")), rs.getString("detail"),
                        rs.getString("status"), rs.getString("pickup_location"),
                        rs.getDate("pickup_date") == null ? null : rs.getDate("pickup_date").toLocalDate(),
                        rs.getTimestamp("create_time").toInstant()), accountId.toString(), operationId.toString());
    }

    public List<SelfServiceRequestVO> list(UUID accountId) {
        return jdbc.query("SELECT request_id, request_type, detail, status, pickup_location, pickup_date, create_time "
                        + "FROM account_self_service_request WHERE account_id = ? ORDER BY create_time DESC, request_id DESC LIMIT 20",
                (rs, row) -> new SelfServiceRequestVO(UUID.fromString(rs.getString("request_id")),
                        SelfServiceRequestType.valueOf(rs.getString("request_type")), rs.getString("detail"),
                        rs.getString("status"), rs.getString("pickup_location"),
                        rs.getDate("pickup_date") == null ? null : rs.getDate("pickup_date").toLocalDate(),
                        rs.getTimestamp("create_time").toInstant()), accountId.toString());
    }

    public boolean matches(UUID accountId, CreateSelfServiceRequestDTO request) {
        return jdbc.query("SELECT request_type, detail, pickup_location, pickup_date FROM account_self_service_request "
                        + "WHERE account_id = ? AND operation_id = ?",
                rs -> rs.next() && request.requestType().name().equals(rs.getString("request_type"))
                        && request.detail().equals(rs.getString("detail"))
                        && equals(request.pickupLocation(), rs.getString("pickup_location"))
                        && equals(request.pickupDate(), rs.getDate("pickup_date") == null
                                ? null : rs.getDate("pickup_date").toLocalDate()),
                accountId.toString(), request.operationId().toString());
    }

    private static boolean equals(Object first, Object second) {
        return java.util.Objects.equals(first, second);
    }
}
