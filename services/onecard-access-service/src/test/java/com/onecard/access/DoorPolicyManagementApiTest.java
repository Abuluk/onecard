package com.onecard.access;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.access.dto.DoorAssetQuery;
import com.onecard.access.dto.DoorAssetStatus;
import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import com.onecard.access.service.AccessSnapshotDeliveryService;
import com.onecard.access.service.DoorPolicyService;
import com.onecard.access.vo.DoorAssetPageVO;
import com.onecard.access.vo.DoorAssetVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.door-policy.management.enabled=true",
        "onecard.access.door-policy.browser-admin.enabled=true",
        "onecard.access.door-policy.browser-admin.tenant-id=school-a",
        "onecard.access.snapshot.management.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-api",
        "onecard.security.callers.door-policy-manage=phase7-door-admin",
        "onecard.security.callers.access-snapshot-manage=phase7-snapshot-admin",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DoorPolicyManagementApiTest {

    private static final String SCOPE = "onecard.access.door-policy.manage";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder accessJwtDecoder;

    @MockitoBean
    private DoorPolicyService service;

    @MockitoBean
    private AccessSnapshotDeliveryService snapshotDeliveryService;

    @Test
    void doorAssetWriteRequiresAllowedCallerScopeAndMatchingTenant() throws Exception {
        String path = "/api/access/management/v1/tenants/school-a/doors/door-1?securityZone=north-zone";
        String body = "{\"deviceId\":null,\"doorType\":\"EGRESS_ROUTE\",\"status\":\"DRAFT\","
                + "\"lockType\":null,\"fireInterface\":null,\"antiPassback\":null,\"interlock\":null,"
                + "\"highSecurity\":null,\"nationalCryptoCredentialRequired\":null,"
                + "\"upsBackupSeconds\":null,\"upsBackupTestPassed\":null,"
                + "\"approvalEvidenceReference\":null}";

        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put(path).header("Authorization", bearer("wrong-client"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(path).header("Authorization", bearer("wrong-scope"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(path).header("Authorization", bearer("wrong-tenant"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        when(service.saveDoorAsset(any(), any())).thenReturn(new DoorAsset("school-a", "door-1", null,
                DoorType.EGRESS_ROUTE, "north-zone", DoorAsset.AssetStatus.DRAFT, null, null,
                null, null, null, null, null, null, null));

        mockMvc.perform(put(path).header("Authorization", bearer("allowed"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.doorId").value("door-1"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        verify(service).saveDoorAsset(any(DoorAsset.class), org.mockito.ArgumentMatchers.eq("phase7-door-admin"));
    }

    @Test
    void browserAdministratorCanReadAndManageOnlyConfiguredTenant() throws Exception {
        when(service.listAssets("school-a")).thenReturn(java.util.List.of());
        when(service.listPolicies("school-a", null, null, 0, 20))
                .thenReturn(new com.onecard.access.vo.DoorPolicyPageVO(java.util.List.of(), 0, 20, 0));
        when(service.listPolicyAuditEvents("school-a", 0, 20))
                .thenReturn(new com.onecard.access.vo.DoorPolicyAuditPageVO(java.util.List.of(), 0, 20, 0));

        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/doors")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/door-policies")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/door-policy-audit-records")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/access/management/v1/tenants/school-b/doors")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isForbidden());
    }

    @Test
    void browserAdministratorCanPageAndFilterDoorAssets() throws Exception {
        DoorAssetVO retiredDoor = new DoorAssetVO("school-a", "T1-N", "controller-1", DoorType.EGRESS_ROUTE,
                "teaching-zone", com.onecard.access.dto.DoorAssetStatus.RETIRED, null, null,
                null, null, null, null, null, null, null, "AC-8000", null, "OSDP", null, null, null, null, null);
        when(service.listAssets("school-a", new DoorAssetQuery("T1", DoorAssetStatus.RETIRED,
                "controller-1", 0, 12)))
                .thenReturn(new DoorAssetPageVO(java.util.List.of(retiredDoor), 0, 12, 1));

        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/doors/page")
                        .param("search", "T1")
                        .param("status", "RETIRED")
                        .param("deviceId", "controller-1")
                        .param("page", "0")
                        .param("size", "12")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].doorId").value("T1-N"))
                .andExpect(jsonPath("$.data.items[0].status").value("RETIRED"));
    }

    @Test
    void browserAdministratorCanRetireDoorAsset() throws Exception {
        DoorAsset retired = new DoorAsset("school-a", "door-1", "controller-1", DoorType.EGRESS_ROUTE,
                "north-zone", DoorAsset.AssetStatus.RETIRED, null, null, null, null, null, null, null, null, null);
        when(service.retireDoorAsset("school-a", "door-1", "replaced controller", "admin-user"))
                .thenReturn(retired);

        mockMvc.perform(post("/api/access/management/v1/tenants/school-a/doors/door-1/retirement")
                        .header("Authorization", bearer("browser-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"replaced controller\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RETIRED"));

        verify(service).retireDoorAsset("school-a", "door-1", "replaced controller", "admin-user");
    }

    @Test
    void browserAdministratorTokenUsesTheSharedApiAudience() throws Exception {
        when(accessJwtDecoder.decode("browser-admin"))
                .thenReturn(Jwt.withTokenValue("browser-admin").header("alg", "none").subject("admin-user")
                        .claim("aud", java.util.List.of("onecard-api"))
                        .claim("realm_access", java.util.Map.of("roles", java.util.List.of("onecard-admin")))
                        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build());

        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/doors")
                        .header("Authorization", bearer("browser-admin")))
                .andExpect(status().isOk());
    }

    @Test
    void doorAssetWritePersistsControllerAndCapacityInventoryFields() throws Exception {
        when(service.saveDoorAsset(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        String body = "{\"deviceId\":\"controller-1\",\"doorType\":\"EGRESS_ROUTE\","
                + "\"status\":\"DRAFT\",\"controllerModel\":\"dev-controller-v1\","
                + "\"firmwareVersion\":\"1.2.3\",\"protocol\":\"dev-access-v1\","
                + "\"commMethod\":\"TLS_TCP\",\"readerProtocol\":\"OSDP_SC\","
                + "\"localCapacity\":1200,\"offlineEventCapacity\":8000,"
                + "\"offlineCacheTtlSeconds\":10,\"lockType\":\"POWER_FAILS_OPEN\","
                + "\"fireInterface\":\"DRY_CONTACT\",\"antiPassback\":true,\"interlock\":false,"
                + "\"highSecurity\":false,\"nationalCryptoCredentialRequired\":false,"
                + "\"upsBackupSeconds\":null,\"upsBackupTestPassed\":null,"
                + "\"approvalEvidenceReference\":null}";

        mockMvc.perform(put("/api/access/management/v1/tenants/school-a/doors/door-1?securityZone=north-zone")
                        .header("Authorization", bearer("allowed"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.controllerModel").value("dev-controller-v1"))
                .andExpect(jsonPath("$.data.firmwareVersion").value("1.2.3"))
                .andExpect(jsonPath("$.data.protocol").value("dev-access-v1"))
                .andExpect(jsonPath("$.data.commMethod").value("TLS_TCP"))
                .andExpect(jsonPath("$.data.readerProtocol").value("OSDP_SC"))
                .andExpect(jsonPath("$.data.localCapacity").value(1200))
                .andExpect(jsonPath("$.data.offlineEventCapacity").value(8000))
                .andExpect(jsonPath("$.data.offlineCacheTtlSeconds").value(10));

        var assetCaptor = forClass(DoorAsset.class);
        verify(service).saveDoorAsset(assetCaptor.capture(), org.mockito.ArgumentMatchers.eq("phase7-door-admin"));
        assertThat(assetCaptor.getValue().localCapacity()).isEqualTo(1200);
        assertThat(assetCaptor.getValue().offlineEventCapacity()).isEqualTo(8000);
    }

    @Test
    void policyDraftRequiresIdempotencyKeyAndMapsTheResultToAnExternalVo() throws Exception {
        DoorPolicy draft = new DoorPolicy("school-a", DoorType.EGRESS_ROUTE, "north-zone", 1,
                DoorPolicy.PolicyStatus.DRAFT, null, null, null, null);
        when(service.saveDraft(any(), any(), any())).thenReturn(draft);
        String path = "/api/access/management/v1/tenants/school-a/door-policies";
        String body = "{\"doorType\":\"EGRESS_ROUTE\",\"securityZone\":\"north-zone\"}";

        mockMvc.perform(post(path).header("Authorization", bearer("allowed"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(path).header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "phase7-draft-0001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.policyVersion").value(1))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        verify(service).saveDraft(any(DoorPolicy.class), org.mockito.ArgumentMatchers.eq("phase7-draft-0001"),
                org.mockito.ArgumentMatchers.eq("phase7-door-admin"));
    }

    @Test
    void idempotencyKeyReuseWithChangedDraftReturnsConflict() throws Exception {
        when(service.saveDraft(any(), any(), any())).thenThrow(new DoorPolicyService.IdempotencyConflictException());

        mockMvc.perform(post("/api/access/management/v1/tenants/school-a/door-policies")
                        .header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "phase7-draft-0002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doorType\":\"EGRESS_ROUTE\",\"securityZone\":\"north-zone\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void snapshotDeliveryRequiresItsOwnScopeCallerAndMatchingTenant() throws Exception {
        Instant now = Instant.now();
        UUID deliveryId = UUID.randomUUID();
        AccessSnapshotDelivery delivery = new AccessSnapshotDelivery(deliveryId, "school-a", "snapshot-key-0001",
                "a".repeat(64), "door-1", "controller-1", "north-zone", UUID.randomUUID(), 1,
                "b".repeat(64), "{}", now.plusSeconds(60), AccessSnapshotDeliveryStatus.PENDING,
                null, null, 0, now, null, now, now);
        when(snapshotDeliveryService.queueForDoor(any(), any(), any(), any())).thenReturn(delivery);

        String queuePath = "/api/access/management/v1/tenants/school-a/doors/door-1/access-snapshot";
        mockMvc.perform(post(queuePath).header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "snapshot-key-0001"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(queuePath).header("Authorization", bearer("snapshot-wrong-caller"))
                        .header("Idempotency-Key", "snapshot-key-0001"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(queuePath).header("Authorization", bearer("snapshot-wrong-tenant"))
                        .header("Idempotency-Key", "snapshot-key-0001"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(queuePath).header("Authorization", bearer("snapshot-allowed"))
                        .header("Idempotency-Key", "snapshot-key-0001"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.deliveryId").value(deliveryId.toString()))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        verify(snapshotDeliveryService).queueForDoor(org.mockito.ArgumentMatchers.eq("school-a"),
                org.mockito.ArgumentMatchers.eq("door-1"), org.mockito.ArgumentMatchers.eq("snapshot-key-0001"),
                org.mockito.ArgumentMatchers.eq("phase7-snapshot-admin"));
    }

    private String bearer(String token) {
        when(accessJwtDecoder.decode(token)).thenReturn(jwt(token));
        return "Bearer " + token;
    }

    private static Jwt jwt(String token) {
        if ("browser-admin".equals(token)) {
            Instant issuedAt = Instant.now();
            return Jwt.withTokenValue(token).header("alg", "none").subject("admin-user")
                    .claim("aud", java.util.List.of("onecard-api"))
                    .claim("realm_access", java.util.Map.of("roles", java.util.List.of("onecard-admin")))
                    .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
        }
        String azp = switch (token) {
            case "snapshot-allowed", "snapshot-wrong-tenant" -> "phase7-snapshot-admin";
            case "snapshot-wrong-caller" -> "unlisted-client";
            case "allowed" -> "phase7-door-admin";
            case "wrong-client" -> "some-other-service";
            default -> "phase7-door-admin";
        };
        String scope = switch (token) {
            case "snapshot-allowed", "snapshot-wrong-caller", "snapshot-wrong-tenant" ->
                    "onecard.access.snapshot.manage";
            case "wrong-scope" -> "onecard.access.other";
            default -> SCOPE;
        };
        String tenant = "wrong-tenant".equals(token) || "snapshot-wrong-tenant".equals(token)
                ? "school-b" : "school-a";
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(azp).claim("azp", azp)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }
}
