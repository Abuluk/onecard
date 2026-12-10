package com.onecard.access;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.access.service.DoorPolicyService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.door-policy.management.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "onecard.security.callers.door-policy-manage=phase7-door-admin",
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

    private String bearer(String token) {
        when(accessJwtDecoder.decode(token)).thenReturn(jwt(token));
        return "Bearer " + token;
    }

    private static Jwt jwt(String token) {
        String azp = switch (token) {
            case "allowed" -> "phase7-door-admin";
            case "wrong-client" -> "some-other-service";
            default -> "phase7-door-admin";
        };
        String scope = "wrong-scope".equals(token) ? "onecard.access.other" : SCOPE;
        String tenant = "wrong-tenant".equals(token) ? "school-b" : "school-a";
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(azp).claim("azp", azp)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }
}
