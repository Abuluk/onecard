package com.onecard.account.mapper;

import com.onecard.account.dto.CreateSelfServiceRequestDTO;
import com.onecard.account.dto.SelfServiceRequestType;
import com.onecard.account.vo.SelfServiceRequestVO;
import com.onecard.account.vo.AdminSelfServiceRequestVO;
import com.onecard.account.vo.SelfServiceHandlingEntryVO;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountSelfServiceMapper {
    private static final String REQUEST_COLUMNS = "request_id, request_type, detail, status, pickup_location, "
            + "pickup_date, create_time, result_note, fulfilled_card_id";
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
        return jdbc.queryForObject("SELECT " + REQUEST_COLUMNS
                        + " FROM account_self_service_request WHERE account_id = ? AND operation_id = ?",
                AccountSelfServiceMapper::mapRequest, accountId.toString(), operationId.toString());
    }

    public List<SelfServiceRequestVO> list(UUID accountId) {
        return jdbc.query("SELECT " + REQUEST_COLUMNS + " FROM account_self_service_request"
                        + " WHERE account_id = ? ORDER BY create_time DESC, request_id DESC LIMIT 20",
                AccountSelfServiceMapper::mapRequest, accountId.toString());
    }

    public List<AdminSelfServiceRequestVO> adminList(String status, UUID requestId, int page, int size) {
        var filter = adminFilter(status, requestId);
        List<Object> arguments = new ArrayList<>(filter.parameters());
        arguments.add(size);
        arguments.add((long) page * size);
        return jdbc.query("SELECT account_id, " + REQUEST_COLUMNS + " FROM account_self_service_request" + filter.sql()
                        + " ORDER BY create_time DESC, request_id DESC LIMIT ? OFFSET ?",
                AccountSelfServiceMapper::mapAdminRequest, arguments.toArray());
    }

    public long adminCount(String status, UUID requestId) {
        var filter = adminFilter(status, requestId);
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_self_service_request" + filter.sql(),
                Long.class, filter.parameters().toArray());
    }

    private static Filter adminFilter(String status, UUID requestId) {
        if (requestId != null) return new Filter(" WHERE request_id = ?", List.of(requestId.toString()));
        if (status != null) return new Filter(" WHERE status = ?", List.of(status));
        return new Filter("", List.of());
    }

    private record Filter(String sql, List<String> parameters) { }

    public AdminSelfServiceRequestVO lockRequest(UUID requestId) {
        return jdbc.query("SELECT account_id, " + REQUEST_COLUMNS
                        + " FROM account_self_service_request WHERE request_id = ? FOR UPDATE",
                AccountSelfServiceMapper::mapAdminRequest, requestId.toString()).stream().findFirst().orElse(null);
    }

    public HandlingAction findAction(UUID operationId) {
        return jdbc.query("SELECT request_id, action, actor, note FROM account_self_service_action WHERE operation_id = ?",
                (rs, row) -> new HandlingAction(UUID.fromString(rs.getString("request_id")), rs.getString("action"),
                        rs.getString("actor"), rs.getString("note")), operationId.toString()).stream()
                .findFirst().orElse(null);
    }

    public List<SelfServiceHandlingEntryVO> history(UUID requestId) {
        return jdbc.query("SELECT action, actor, note, create_time FROM account_self_service_action"
                        + " WHERE request_id = ? ORDER BY create_time, operation_id",
                (rs, row) -> new SelfServiceHandlingEntryVO(rs.getString("action"), rs.getString("actor"),
                        rs.getString("note"), rs.getTimestamp("create_time").toInstant()), requestId.toString());
    }

    public void recordAction(UUID operationId, HandlingAction action) {
        jdbc.update("INSERT INTO account_self_service_action (operation_id, request_id, action, actor, note)"
                        + " VALUES (?, ?, ?, ?, ?)",
                operationId.toString(), action.requestId().toString(), action.action(), action.actor(), action.note());
    }

    public void resolve(UUID requestId, String status, String note, UUID cardId) {
        jdbc.update("UPDATE account_self_service_request SET status = ?, result_note = ?, fulfilled_card_id = ?,"
                        + " update_time = CURRENT_TIMESTAMP WHERE request_id = ?",
                status, note, cardId == null ? null : cardId.toString(), requestId.toString());
    }

    private static AdminSelfServiceRequestVO mapAdminRequest(ResultSet rs, int row) throws SQLException {
        return new AdminSelfServiceRequestVO(UUID.fromString(rs.getString("account_id")), mapRequest(rs, row));
    }

    private static SelfServiceRequestVO mapRequest(ResultSet rs, int row) throws SQLException {
        var pickup = rs.getDate("pickup_date");
        String cardId = rs.getString("fulfilled_card_id");
        return new SelfServiceRequestVO(UUID.fromString(rs.getString("request_id")),
                SelfServiceRequestType.valueOf(rs.getString("request_type")), rs.getString("detail"),
                rs.getString("status"), rs.getString("pickup_location"), pickup == null ? null : pickup.toLocalDate(),
                rs.getTimestamp("create_time").toInstant(), rs.getString("result_note"),
                cardId == null ? null : UUID.fromString(cardId));
    }

    public record HandlingAction(UUID requestId, String action, String actor, String note) { }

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
