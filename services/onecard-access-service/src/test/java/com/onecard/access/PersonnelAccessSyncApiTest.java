package com.onecard.access;

import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchVO;
import com.onecard.access.api.dto.PersonnelAccessSyncResultVO;
import com.onecard.access.api.dto.PersonnelAccessSyncStatus;
import com.onecard.access.service.PersonnelAccessIngestionService;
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
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.personnel-sync.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "onecard.security.callers.personnel-sync-write=phase7-hr-sync",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonnelAccessSyncApiTest {

    private static final String REQUIRED_SCOPE = "onecard.access.personnel-sync.write";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private PersonnelAccessIngestionService ingestionService;

    @Test
    void acceptsAValidatedTenantBoundPersonnelBatch() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(jwtDecoder.decode("allowed")).thenReturn(jwt("allowed", "phase7-hr-sync", REQUIRED_SCOPE, "school-a"));
        when(ingestionService.synchronize(eq("school-a"), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PersonnelAccessSyncBatchVO(List.of(new PersonnelAccessSyncResultVO(eventId,
                        "person-00017", 1, PersonnelAccessSyncStatus.APPLIED, 1))));
        String body = "{\"events\":[{\"event\":{\"eventId\":\"" + eventId
                + "\",\"sourceRevision\":1,\"personId\":\"person-00017\",\"fullName\":\"Synthetic Person\","
                + "\"departmentCode\":\"DEPT-02\",\"personnelType\":\"FORMAL\","
                + "\"employmentStatus\":\"ACTIVE\",\"documentReference\":\"doc-ref\","
                + "\"hireDate\":\"2021-03-01\",\"terminationDate\":null,"
                + "\"cardCredentialRef\":\"card-ref\"},\"assignments\":[{\"permissionRef\":\"north-door\","
                + "\"scopeRef\":\"north-zone\",\"validFrom\":\"2026-12-10T00:00:00Z\","
                + "\"validUntil\":\"2027-12-10T00:00:00Z\"}]}]}";

        mockMvc.perform(post(path("school-a")).header("Authorization", "Bearer allowed")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.data.results[0].permissionChanges").value(1));

        verify(ingestionService).synchronize(eq("school-a"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void restrictsPersonnelIngestionToTheAllowlistedTenantBoundScope() throws Exception {
        when(jwtDecoder.decode("wrong-scope")).thenReturn(jwt("wrong-scope", "phase7-hr-sync",
                "onecard.access.audit.read", "school-a"));
        when(jwtDecoder.decode("wrong-caller")).thenReturn(jwt("wrong-caller", "other-client", REQUIRED_SCOPE,
                "school-a"));
        when(jwtDecoder.decode("wrong-tenant")).thenReturn(jwt("wrong-tenant", "phase7-hr-sync", REQUIRED_SCOPE,
                "school-b"));

        for (String token : List.of("wrong-scope", "wrong-caller", "wrong-tenant")) {
            mockMvc.perform(post(path("school-a")).header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"events\":[]}"))
                    .andExpect(status().isForbidden());
        }
    }

    private static Jwt jwt(String token, String caller, String scope, String tenant) {
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(caller).claim("azp", caller)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }

    private static String path(String tenant) {
        return "/api/access/internal/v1/tenants/" + tenant + "/personnel-events";
    }
}
