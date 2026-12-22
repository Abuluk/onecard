package com.onecard.access.mapper;

import com.onecard.access.dto.DoorGroupDTO;
import com.onecard.access.dto.DoorGroupQuery;
import com.onecard.access.dto.PersonnelDTO;
import com.onecard.access.dto.PersonnelCardDTO;
import com.onecard.access.dto.PersonnelCardUpdateDTO;
import com.onecard.access.dto.PersonnelQuery;
import com.onecard.access.vo.AccessCardVO;
import com.onecard.access.vo.AccessPersonVO;
import com.onecard.access.vo.DoorGroupVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessAuthorizationMapper {

    private final JdbcTemplate jdbc;

    public AccessAuthorizationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DoorGroupVO> findGroups(String tenantId, DoorGroupQuery query) {
        StringBuilder sql = new StringBuilder("SELECT g.group_id, g.tenant_id, g.group_name, g.building, "
                + "g.policy_ref, g.access_hours, g.group_status, "
                + "(SELECT COUNT(*) FROM access_door_group_door d WHERE d.tenant_id = g.tenant_id "
                + "AND d.group_id = g.group_id), "
                + "(SELECT COUNT(*) FROM access_door_group_member m WHERE m.tenant_id = g.tenant_id "
                + "AND m.group_id = g.group_id) FROM access_door_group g WHERE g.tenant_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(tenantId);
        appendGroupFilters(sql, parameters, query);
        sql.append(" ORDER BY g.group_name, g.group_id LIMIT ? OFFSET ?");
        parameters.add(query.size());
        parameters.add((long) query.page() * query.size());
        return jdbc.query(sql.toString(), (rs, row) -> new DoorGroupVO(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                rs.getLong(8), rs.getLong(9), List.of(), List.of()), parameters.toArray());
    }

    public long countGroups(String tenantId, DoorGroupQuery query) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM access_door_group g WHERE g.tenant_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(tenantId);
        appendGroupFilters(sql, parameters, query);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    private void appendGroupFilters(StringBuilder sql, List<Object> parameters, DoorGroupQuery query) {
        if (query.search() != null && !query.search().isBlank()) {
            sql.append(" AND (LOWER(g.group_name) LIKE ? OR LOWER(g.building) LIKE ? OR LOWER(g.policy_ref) LIKE ?)");
            String pattern = "%" + query.search().trim().toLowerCase(java.util.Locale.ROOT) + "%";
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        if (query.active() != null) {
            sql.append(" AND g.group_status = ?");
            parameters.add(query.active() ? "ACTIVE" : "INACTIVE");
        }
    }

    public DoorGroupVO findGroup(String tenantId, String groupId) {
        List<DoorGroupVO> rows = jdbc.query("SELECT group_id, tenant_id, group_name, building, policy_ref, "
                        + "access_hours, group_status FROM access_door_group WHERE tenant_id = ? AND group_id = ?",
                (rs, row) -> new DoorGroupVO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), 0, 0, findDoorIds(tenantId, groupId),
                        findMemberIds(tenantId, groupId)), tenantId, groupId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void insertGroup(String groupId, String tenantId, DoorGroupDTO request, Instant now) {
        jdbc.update("INSERT INTO access_door_group (group_id, tenant_id, group_name, building, policy_ref, "
                        + "access_hours, group_status, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
                groupId, tenantId, request.name(), request.building(), request.policyRef(), request.accessHours(),
                Timestamp.from(now), Timestamp.from(now));
    }

    public void updateGroup(String tenantId, String groupId, DoorGroupDTO request, Instant now) {
        int updated = jdbc.update("UPDATE access_door_group SET group_name = ?, building = ?, policy_ref = ?, "
                        + "access_hours = ?, update_time = ? WHERE tenant_id = ? AND group_id = ? AND group_status <> 'RETIRED'",
                request.name(), request.building(), request.policyRef(), request.accessHours(), Timestamp.from(now),
                tenantId, groupId);
        if (updated != 1) throw new IllegalArgumentException("Door group does not exist or is retired");
    }

    public void updateGroupStatus(String tenantId, String groupId, String status, Instant now) {
        int updated = jdbc.update("UPDATE access_door_group SET group_status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND group_id = ?", status, Timestamp.from(now), tenantId, groupId);
        if (updated != 1) throw new IllegalArgumentException("Door group does not exist");
    }

    public void replaceGroupDoors(String tenantId, String groupId, List<String> doorIds, Instant now) {
        jdbc.update("DELETE FROM access_door_group_door WHERE tenant_id = ? AND group_id = ?", tenantId, groupId);
        if (!doorIds.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO access_door_group_door (tenant_id, group_id, door_id, create_time) VALUES (?, ?, ?, ?)",
                    doorIds, doorIds.size(), (ps, doorId) -> {
                        ps.setString(1, tenantId);
                        ps.setString(2, groupId);
                        ps.setString(3, doorId);
                        ps.setTimestamp(4, Timestamp.from(now));
                    });
        }
    }

    public List<String> findDoorIds(String tenantId, String groupId) {
        return jdbc.query("SELECT door_id FROM access_door_group_door WHERE tenant_id = ? AND group_id = ? ORDER BY door_id",
                (rs, row) -> rs.getString(1), tenantId, groupId);
    }

    public List<String> findMemberIds(String tenantId, String groupId) {
        return jdbc.query("SELECT person_id FROM access_door_group_member WHERE tenant_id = ? AND group_id = ? "
                        + "ORDER BY person_id", (rs, row) -> rs.getString(1), tenantId, groupId);
    }

    public List<String> findGroupIdsForPerson(String tenantId, String personId) {
        return jdbc.query("SELECT group_id FROM access_door_group_member WHERE tenant_id = ? AND person_id = ? "
                        + "ORDER BY group_id", (rs, row) -> rs.getString(1), tenantId, personId);
    }

    public List<String> findActiveGroupIdsForPerson(String tenantId, String personId) {
        return jdbc.query("SELECT m.group_id FROM access_door_group_member m "
                        + "JOIN access_door_group g ON g.tenant_id = m.tenant_id AND g.group_id = m.group_id "
                        + "JOIN access_personnel p ON p.tenant_id = m.tenant_id AND p.person_id = m.person_id "
                        + "WHERE m.tenant_id = ? AND m.person_id = ? AND g.group_status = 'ACTIVE' "
                        + "AND p.person_status = 'ACTIVE' "
                        + "ORDER BY m.group_id", (rs, row) -> rs.getString(1), tenantId, personId);
    }

    public void addMember(String tenantId, String groupId, String personId, String sourceSystem, Instant now) {
        try {
            jdbc.update("INSERT INTO access_door_group_member (tenant_id, group_id, person_id, source_system, create_time) "
                            + "VALUES (?, ?, ?, ?, ?)", tenantId, groupId, personId, sourceSystem, Timestamp.from(now));
        } catch (DuplicateKeyException ignored) {
            // Adding an existing member is idempotent.
        }
    }

    public void removeMember(String tenantId, String groupId, String personId) {
        jdbc.update("DELETE FROM access_door_group_member WHERE tenant_id = ? AND group_id = ? AND person_id = ?",
                tenantId, groupId, personId);
    }

    public List<AccessPersonVO> findPeople(String tenantId, PersonnelQuery query) {
        StringBuilder sql = new StringBuilder("SELECT p.person_id, p.source_system, p.display_name, p.department_code, "
                + "p.personnel_type, p.employment_status, p.person_status, "
                + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id), "
                + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id AND c.card_status = 'ACTIVE') "
                + "FROM access_personnel p WHERE p.tenant_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(tenantId);
        if (query.search() != null && !query.search().isBlank()) {
            sql.append(" AND (LOWER(p.person_id) LIKE ? OR LOWER(p.display_name) LIKE ? OR LOWER(p.department_code) LIKE ?)");
            String pattern = "%" + query.search().trim().toLowerCase(java.util.Locale.ROOT) + "%";
            parameters.add(pattern); parameters.add(pattern); parameters.add(pattern);
        }
        if (query.status() != null && !query.status().isBlank()) {
            sql.append(" AND p.person_status = ?");
            parameters.add(query.status());
        }
        sql.append(" ORDER BY p.display_name, p.person_id LIMIT ? OFFSET ?");
        parameters.add(query.size()); parameters.add((long) query.page() * query.size());
        return jdbc.query(sql.toString(), (rs, row) -> new AccessPersonVO(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                rs.getLong(8), rs.getLong(9)), parameters.toArray());
    }

    public List<AccessPersonVO> findPeopleByGroup(String tenantId, String groupId) {
        return jdbc.query("SELECT p.person_id, p.source_system, p.display_name, p.department_code, "
                        + "p.personnel_type, p.employment_status, p.person_status, "
                        + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id), "
                        + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id AND c.card_status = 'ACTIVE') "
                        + "FROM access_personnel p JOIN access_door_group_member m ON m.tenant_id = p.tenant_id "
                        + "AND m.person_id = p.person_id WHERE m.tenant_id = ? AND m.group_id = ? "
                        + "ORDER BY p.display_name, p.person_id",
                (rs, row) -> new AccessPersonVO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(8), rs.getLong(9)),
                tenantId, groupId);
    }

    public long countPeople(String tenantId, PersonnelQuery query) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM access_personnel p WHERE p.tenant_id = ?");
        List<Object> parameters = new ArrayList<>(); parameters.add(tenantId);
        if (query.search() != null && !query.search().isBlank()) {
            sql.append(" AND (LOWER(p.person_id) LIKE ? OR LOWER(p.display_name) LIKE ? OR LOWER(p.department_code) LIKE ?)");
            String pattern = "%" + query.search().trim().toLowerCase(java.util.Locale.ROOT) + "%";
            parameters.add(pattern); parameters.add(pattern); parameters.add(pattern);
        }
        if (query.status() != null && !query.status().isBlank()) { sql.append(" AND p.person_status = ?"); parameters.add(query.status()); }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public AccessPersonVO findPerson(String tenantId, String personId) {
        List<AccessPersonVO> rows = jdbc.query("SELECT p.person_id, p.source_system, p.display_name, p.department_code, "
                        + "p.personnel_type, p.employment_status, p.person_status, "
                        + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id), "
                        + "(SELECT COUNT(*) FROM access_personnel_card c WHERE c.tenant_id = p.tenant_id AND c.person_id = p.person_id AND c.card_status = 'ACTIVE') "
                        + "FROM access_personnel p WHERE p.tenant_id = ? AND p.person_id = ?",
                (rs, row) -> new AccessPersonVO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(8), rs.getLong(9)),
                tenantId, personId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void insertPerson(String tenantId, PersonnelDTO request, Instant now) {
        jdbc.update("INSERT INTO access_personnel (tenant_id, person_id, source_system, display_name, department_code, "
                        + "personnel_type, employment_status, person_status, create_time, update_time) VALUES (?, ?, 'standalone', ?, ?, ?, ?, 'ACTIVE', ?, ?)",
                tenantId, request.personId(), request.displayName(), request.departmentCode(), request.personnelType(),
                request.employmentStatus(), Timestamp.from(now), Timestamp.from(now));
    }

    public void updatePersonStatus(String tenantId, String personId, String status, Instant now) {
        int updated = jdbc.update("UPDATE access_personnel SET person_status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND person_id = ?", status, Timestamp.from(now), tenantId, personId);
        if (updated != 1) throw new IllegalArgumentException("Personnel does not exist");
    }

    public void updatePerson(String tenantId, String personId, PersonnelDTO request, Instant now) {
        int updated = jdbc.update("UPDATE access_personnel SET display_name = ?, department_code = ?, "
                        + "personnel_type = ?, employment_status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND person_id = ?", request.displayName(), request.departmentCode(),
                request.personnelType(), request.employmentStatus(), Timestamp.from(now), tenantId, personId);
        if (updated != 1) throw new IllegalArgumentException("Personnel does not exist");
    }

    public List<AccessCardVO> findCards(String tenantId, String personId) {
        return jdbc.query("SELECT card_id, person_id, masked_number, issuer, card_status, valid_from, valid_until "
                        + "FROM access_personnel_card WHERE tenant_id = ? AND person_id = ? ORDER BY create_time DESC",
                (rs, row) -> new AccessCardVO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant()),
                tenantId, personId);
    }

    public List<CardReference> findActiveCardReferences(String tenantId, String personId) {
        return jdbc.query("SELECT credential_ref, valid_from, valid_until FROM access_personnel_card "
                        + "WHERE tenant_id = ? AND person_id = ? AND card_status = 'ACTIVE' ORDER BY create_time",
                (rs, row) -> new CardReference(rs.getString(1), rs.getTimestamp(2).toInstant(),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant()), tenantId, personId);
    }

    public record CardReference(String credentialRef, Instant validFrom, Instant validUntil) {
    }

    public void insertCard(String cardId, String tenantId, String personId, PersonnelCardDTO request, Instant validFrom,
            Instant now) {
        jdbc.update("INSERT INTO access_personnel_card (card_id, tenant_id, person_id, source_system, credential_ref, "
                        + "masked_number, issuer, card_status, valid_from, valid_until, create_time, update_time) "
                        + "VALUES (?, ?, ?, 'standalone', ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)", cardId, tenantId, personId,
                request.credentialRef(), request.maskedNumber(), request.issuer(), Timestamp.from(validFrom),
                request.validUntil() == null ? null : Timestamp.from(request.validUntil()), Timestamp.from(now), Timestamp.from(now));
    }

    public void updateCardStatus(String tenantId, String personId, String cardId, String status, Instant now) {
        int updated = jdbc.update("UPDATE access_personnel_card SET card_status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND person_id = ? AND card_id = ?", status, Timestamp.from(now),
                tenantId, personId, cardId);
        if (updated != 1) throw new IllegalArgumentException("Card does not exist");
    }

    public void updateCard(String tenantId, String personId, String cardId, PersonnelCardUpdateDTO request,
            Instant validFrom, Instant now) {
        int updated = jdbc.update("UPDATE access_personnel_card SET masked_number = ?, issuer = ?, valid_from = ?, "
                        + "valid_until = ?, update_time = ? WHERE tenant_id = ? AND person_id = ? AND card_id = ?",
                request.maskedNumber(), request.issuer(), Timestamp.from(validFrom),
                request.validUntil() == null ? null : Timestamp.from(request.validUntil()), Timestamp.from(now),
                tenantId, personId, cardId);
        if (updated != 1) throw new IllegalArgumentException("Card does not exist");
    }
}
