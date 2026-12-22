package com.onecard.access.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class PersonnelCredentialReferenceMapper {

    private final JdbcTemplate jdbc;

    public PersonnelCredentialReferenceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<CredentialReference> findForPerson(String tenantId, String sourceSystem, String personId) {
        return jdbc.query("SELECT scope_ref, credential_ref, valid_from, valid_until "
                        + "FROM access_personnel_credential_ref "
                        + "WHERE tenant_id = ? AND source_system = ? AND person_id = ? ORDER BY scope_ref",
                (resultSet, rowNumber) -> new CredentialReference(resultSet.getString("scope_ref"),
                        resultSet.getString("credential_ref"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()), tenantId, sourceSystem, personId);
    }

    public List<CredentialReference> findForScope(String tenantId, String sourceSystem, String scopeRef) {
        return jdbc.query("SELECT scope_ref, credential_ref, person_id, valid_from, valid_until "
                        + "FROM access_personnel_credential_ref "
                        + "WHERE tenant_id = ? AND source_system = ? AND scope_ref = ? "
                        + "ORDER BY person_id",
                (resultSet, rowNumber) -> new CredentialReference(resultSet.getString("scope_ref"),
                        resultSet.getString("credential_ref"), resultSet.getString("person_id"),
                        resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()), tenantId, sourceSystem, scopeRef);
    }

    public List<CredentialReference> findForScope(String tenantId, String scopeRef) {
        return jdbc.query("SELECT scope_ref, credential_ref, person_id, valid_from, valid_until "
                        + "FROM access_personnel_credential_ref WHERE tenant_id = ? AND scope_ref = ? "
                        + "ORDER BY source_system, person_id",
                (resultSet, rowNumber) -> new CredentialReference(resultSet.getString("scope_ref"),
                        resultSet.getString("credential_ref"), resultSet.getString("person_id"),
                        resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()), tenantId, scopeRef);
    }

    public boolean upsert(String tenantId, String sourceSystem, String personId, String scopeRef,
            String credentialRef, Instant validFrom, Instant validUntil, Instant changedAt) {
        CredentialReference current = findOne(tenantId, sourceSystem, personId, scopeRef);
        if (current != null && current.credentialRef().equals(credentialRef)
                && current.validFrom().equals(validFrom) && current.validUntil().equals(validUntil)) {
            return false;
        }
        if (current == null) {
            try {
                jdbc.update("INSERT INTO access_personnel_credential_ref (tenant_id, source_system, person_id, "
                                + "scope_ref, credential_ref, valid_from, valid_until, create_time, update_time) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", tenantId, sourceSystem, personId, scopeRef,
                        credentialRef, Timestamp.from(validFrom), Timestamp.from(validUntil), Timestamp.from(changedAt),
                        Timestamp.from(changedAt));
                return true;
            } catch (DuplicateKeyException duplicate) {
                current = findOne(tenantId, sourceSystem, personId, scopeRef);
                if (current == null) throw duplicate;
            }
        }
        int updated = jdbc.update("UPDATE access_personnel_credential_ref SET credential_ref = ?, valid_from = ?, "
                        + "valid_until = ?, update_time = ? WHERE tenant_id = ? AND source_system = ? AND person_id = ? "
                        + "AND scope_ref = ?", credentialRef, Timestamp.from(validFrom), Timestamp.from(validUntil),
                Timestamp.from(changedAt), tenantId, sourceSystem, personId, scopeRef);
        if (updated != 1) throw new IllegalStateException("Personnel credential reference changed concurrently");
        return true;
    }

    public boolean upsertAdditional(String tenantId, String sourceSystem, String personId, String scopeRef,
            String credentialRef, Instant validFrom, Instant validUntil, Instant changedAt) {
        List<CredentialReference> existing = jdbc.query("SELECT scope_ref, credential_ref, valid_from, valid_until "
                        + "FROM access_personnel_credential_ref WHERE tenant_id = ? AND source_system = ? "
                        + "AND person_id = ? AND scope_ref = ? AND credential_ref = ?",
                (resultSet, rowNumber) -> new CredentialReference(resultSet.getString("scope_ref"),
                        resultSet.getString("credential_ref"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()), tenantId, sourceSystem, personId, scopeRef,
                credentialRef);
        if (!existing.isEmpty() && existing.getFirst().validFrom().equals(validFrom)
                && existing.getFirst().validUntil().equals(validUntil)) return false;
        if (existing.isEmpty()) {
            jdbc.update("INSERT INTO access_personnel_credential_ref (tenant_id, source_system, person_id, "
                            + "scope_ref, credential_ref, valid_from, valid_until, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", tenantId, sourceSystem, personId, scopeRef,
                    credentialRef, Timestamp.from(validFrom), Timestamp.from(validUntil), Timestamp.from(changedAt),
                    Timestamp.from(changedAt));
        } else {
            jdbc.update("UPDATE access_personnel_credential_ref SET valid_from = ?, valid_until = ?, update_time = ? "
                            + "WHERE tenant_id = ? AND source_system = ? AND person_id = ? AND scope_ref = ? "
                            + "AND credential_ref = ?", Timestamp.from(validFrom), Timestamp.from(validUntil),
                    Timestamp.from(changedAt), tenantId, sourceSystem, personId, scopeRef, credentialRef);
        }
        return true;
    }

    public boolean deleteCredential(String tenantId, String sourceSystem, String personId, String scopeRef,
            String credentialRef) {
        return jdbc.update("DELETE FROM access_personnel_credential_ref WHERE tenant_id = ? AND source_system = ? "
                        + "AND person_id = ? AND scope_ref = ? AND credential_ref = ?", tenantId, sourceSystem,
                personId, scopeRef, credentialRef) == 1;
    }

    public boolean delete(String tenantId, String sourceSystem, String personId, String scopeRef) {
        return jdbc.update("DELETE FROM access_personnel_credential_ref "
                        + "WHERE tenant_id = ? AND source_system = ? AND person_id = ? AND scope_ref = ?",
                tenantId, sourceSystem, personId, scopeRef) == 1;
    }

    private CredentialReference findOne(String tenantId, String sourceSystem, String personId, String scopeRef) {
        List<CredentialReference> rows = jdbc.query("SELECT scope_ref, credential_ref, valid_from, valid_until "
                        + "FROM access_personnel_credential_ref "
                        + "WHERE tenant_id = ? AND source_system = ? AND person_id = ? AND scope_ref = ?",
                (resultSet, rowNumber) -> new CredentialReference(resultSet.getString("scope_ref"),
                        resultSet.getString("credential_ref"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()), tenantId, sourceSystem, personId, scopeRef);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public record CredentialReference(String scopeRef, String credentialRef, String personId, Instant validFrom,
            Instant validUntil) {
        public CredentialReference(String scopeRef, String credentialRef, Instant validFrom, Instant validUntil) {
            this(scopeRef, credentialRef, null, validFrom, validUntil);
        }
    }
}
