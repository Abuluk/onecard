package com.onecard.risk.mapper;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskManagementCommandMapper {
    private final JdbcTemplate jdbc;

    public RiskManagementCommandMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Command find(String operationId) {
        List<Command> commands = jdbc.query("SELECT operation_type, request_hash, result_payload "
                        + "FROM risk_management_command WHERE operation_id = ?",
                (rs, row) -> new Command(rs.getString(1), rs.getString(2), rs.getString(3)), operationId);
        return commands.isEmpty() ? null : commands.getFirst();
    }

    public void begin(String operationId, String type, String hash) {
        jdbc.update("INSERT INTO risk_management_command (operation_id, operation_type, request_hash, result_payload) "
                + "VALUES (?, ?, ?, '{}')", operationId, type, hash);
    }

    public void complete(String operationId, String payload) {
        jdbc.update("UPDATE risk_management_command SET result_payload = ?, update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE operation_id = ?", payload, operationId);
    }

    public record Command(String type, String hash, String payload) { }
}
