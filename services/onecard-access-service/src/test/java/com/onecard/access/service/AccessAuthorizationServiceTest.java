package com.onecard.access.service;

import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.dto.DoorGroupDTO;
import com.onecard.access.dto.DoorGroupDoorSetDTO;
import com.onecard.access.dto.DoorGroupMemberDTO;
import com.onecard.access.dto.PersonnelCardDTO;
import com.onecard.access.dto.PersonnelDTO;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorType;
import com.onecard.access.mapper.AccessAuthorizationMapper;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessOverviewMapper;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AccessAuthorizationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");

    @Test
    void removesPermissionsAndCredentialReferencesWhenMembershipOrCardIsRevoked() {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:access_authorization_service;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            JsonMapper jsonMapper = JsonMapper.builder().build();
            AccessAuthorizationMapper authorizationMapper = new AccessAuthorizationMapper(jdbc);
            AccessDoorPolicyMapper doorMapper = new AccessDoorPolicyMapper(jdbc, jsonMapper);
            AccessPermissionMapper permissionMapper = new AccessPermissionMapper(jdbc);
            PersonnelCredentialReferenceMapper credentialMapper = new PersonnelCredentialReferenceMapper(jdbc);
            AccessSnapshotRefreshMapper refreshMapper = new AccessSnapshotRefreshMapper(jdbc);
            AccessPermissionSyncService permissionSyncService = new AccessPermissionSyncService(permissionMapper,
                    new AccessSecurityAuditEventService(new AccessSecurityAuditEventMapper(jdbc)), refreshMapper,
                    jsonMapper, Clock.fixed(NOW, ZoneOffset.UTC));
            AccessAuthorizationService service = new AccessAuthorizationService(authorizationMapper, doorMapper,
                    permissionMapper, credentialMapper, refreshMapper, permissionSyncService,
                    new AccessOverviewMapper(jdbc), Clock.fixed(NOW, ZoneOffset.UTC));

            doorMapper.saveAsset(new DoorAsset("school-a", "door-1", null, DoorType.EGRESS_ROUTE, "zone-1",
                    DoorAsset.AssetStatus.DRAFT, null, null, null, null, null, null, null, null, null), NOW);
            service.createPerson("school-a", new PersonnelDTO("person-1", "林知远", "CS", "学生", "ACTIVE"));
            var group = service.createGroup("school-a", new DoorGroupDTO("group-1", "一号楼", "teaching", "08:00-20:00"));
            service.replaceDoors("school-a", group.groupId(), new DoorGroupDoorSetDTO(java.util.List.of("door-1")));
            service.createCard("school-a", "person-1", new PersonnelCardDTO("opaque-card-1", "•••• 2086",
                    "campus", NOW, null));
            service.addMember("school-a", group.groupId(), new DoorGroupMemberDTO("person-1"));

            assertThat(permissionMapper.findActiveForSubject("school-a", "standalone", "person-1"))
                    .singleElement().extracting(permission -> permission.status()).isEqualTo(AccessPermissionStatus.ACTIVE);
            assertThat(credentialMapper.findForPerson("school-a", "standalone", "person-1")).hasSize(1);

            service.removeMember("school-a", group.groupId(), "person-1");

            assertThat(permissionMapper.findActiveForSubject("school-a", "standalone", "person-1")).isEmpty();
            assertThat(credentialMapper.findForPerson("school-a", "standalone", "person-1")).isEmpty();

            service.replaceDoors("school-a", group.groupId(), new DoorGroupDoorSetDTO(java.util.List.of()));
            assertThat(service.getGroup("school-a", group.groupId()).doorIds()).isEmpty();
        } finally {
            dataSource.destroy();
        }
    }
}
