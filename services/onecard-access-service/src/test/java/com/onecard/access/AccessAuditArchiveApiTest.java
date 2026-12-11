package com.onecard.access;

import com.onecard.access.entity.AccessAuditArchive;
import com.onecard.access.service.AccessAuditArchiveService;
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
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.audit.archive.enabled=true",
        "onecard.access.audit.archive.bucket=phase7-test-audit",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "onecard.security.callers.audit-archive-manage=phase7-archive-admin",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessAuditArchiveApiTest {

    private static final String REQUIRED_SCOPE = "onecard.access.audit.archive.manage";
    private static final Instant RANGE_START = Instant.parse("2020-01-01T00:00:00Z");
    private static final Instant RANGE_END = Instant.parse("2020-01-02T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private AccessAuditArchiveService archiveService;

    @Test
    void archivesRestoresAndRetrievesTenantBoundAuditData() throws Exception {
        UUID archiveId = UUID.randomUUID();
        when(jwtDecoder.decode("allowed"))
                .thenReturn(jwt("allowed", "phase7-archive-admin", REQUIRED_SCOPE, "school-a"));
        when(archiveService.archiveRange("school-a", RANGE_START, RANGE_END, "phase7-archive-admin"))
                .thenReturn(archive(archiveId));
        when(archiveService.search("school-a", 0, 50))
                .thenReturn(new AccessAuditArchiveService.ArchivePage(1, 0, 50, List.of(archive(archiveId))));
        when(archiveService.find("school-a", archiveId)).thenReturn(archive(archiveId));
        when(archiveService.restore("school-a", archiveId)).thenReturn(new AccessAuditArchiveService.ArchiveRestoration(
                archiveId, "a".repeat(64), new AccessAuditArchiveService.ArchivePayload("school-a", RANGE_START,
                        RANGE_END, List.of(Map.of("event_id", "event-1")), List.of(), List.of())));

        mockMvc.perform(post(path("school-a")).header("Authorization", "Bearer allowed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rangeStart\":\"2020-01-01T00:00:00Z\","
                                + "\"rangeEnd\":\"2020-01-02T00:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archiveId").value(archiveId.toString()))
                .andExpect(jsonPath("$.data.requestedBy").value("phase7-archive-admin"));

        mockMvc.perform(get(path("school-a") + "/" + archiveId).header("Authorization", "Bearer allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recordCount").value(3));

        mockMvc.perform(get(path("school-a")).header("Authorization", "Bearer allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].archiveId").value(archiveId.toString()));

        mockMvc.perform(get(path("school-a") + "/" + archiveId + "/restoration")
                        .header("Authorization", "Bearer allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.securityEvents[0].event_id").value("event-1"));

        verify(archiveService).archiveRange("school-a", RANGE_START, RANGE_END, "phase7-archive-admin");
        verify(archiveService).restore("school-a", archiveId);
    }

    @Test
    void rejectsMalformedRangesAndUnapprovedArchiveCallers() throws Exception {
        when(jwtDecoder.decode("allowed")).thenReturn(jwt("allowed", "phase7-archive-admin", REQUIRED_SCOPE, "school-a"));
        when(jwtDecoder.decode("wrong-scope"))
                .thenReturn(jwt("wrong-scope", "phase7-archive-admin", "onecard.access.audit.read", "school-a"));
        when(jwtDecoder.decode("wrong-caller"))
                .thenReturn(jwt("wrong-caller", "other-client", REQUIRED_SCOPE, "school-a"));
        when(jwtDecoder.decode("wrong-tenant"))
                .thenReturn(jwt("wrong-tenant", "phase7-archive-admin", REQUIRED_SCOPE, "school-b"));

        mockMvc.perform(post(path("school-a")).header("Authorization", "Bearer allowed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rangeStart\":\"2020-01-02T00:00:00Z\","
                                + "\"rangeEnd\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest());

        for (String token : List.of("wrong-scope", "wrong-caller", "wrong-tenant")) {
            mockMvc.perform(get(path("school-a") + "/" + UUID.randomUUID())
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    private static AccessAuditArchive archive(UUID archiveId) {
        return new AccessAuditArchive(archiveId, "school-a", "phase7-archive-admin", RANGE_START, RANGE_END,
                3, "a".repeat(64), "access-audit/school-a/archive.json", "version-1",
                Instant.parse("2030-01-01T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"));
    }

    private static Jwt jwt(String token, String caller, String scope, String tenant) {
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(caller).claim("azp", caller)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }

    private static String path(String tenant) {
        return "/api/access/management/v1/tenants/" + tenant + "/audit-archives";
    }
}
