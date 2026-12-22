package com.onecard.access;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.service.AccessSecurityAuditEventService;
import com.onecard.access.vo.AccessSecurityAuditPageVO;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.audit.query.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "onecard.security.callers.access-audit-read=phase7-audit-reader",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessSecurityAuditEventApiTest {

    private static final String SCOPE = "onecard.access.audit.read";
    private static final String QUERY = "?eventType=REVOCATION&occurredFrom=2026-11-30T00:00:00Z"
            + "&occurredTo=2026-12-01T00:00:00Z&page=0&size=25";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder accessJwtDecoder;

    @MockitoBean
    private AccessSecurityAuditEventService auditService;

    @Test
    void auditSearchRequiresAllowedCallerScopeAndMatchingTenant() throws Exception {
        String path = "/api/access/audit/v1/tenants/school-a/events" + QUERY;

        mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).header("Authorization", bearer("wrong-client")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer("wrong-scope")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer("wrong-tenant")))
                .andExpect(status().isForbidden());

        when(auditService.search(eq("school-a"), any(AccessAuditEventQuery.class)))
                .thenReturn(new AccessSecurityAuditPageVO(0, 0, 25, List.of()));
        mockMvc.perform(get(path).header("Authorization", bearer("allowed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.events").isArray());

        verify(auditService).search(eq("school-a"), any(AccessAuditEventQuery.class));
    }

    @Test
    void auditSearchRequiresAValidTimeWindow() throws Exception {
        mockMvc.perform(get("/api/access/audit/v1/tenants/school-a/events"
                        + "?eventType=FIRE_RELEASE&occurredFrom=2026-12-01T00:00:00Z"
                        + "&occurredTo=2026-11-30T00:00:00Z&page=0&size=25")
                        .header("Authorization", bearer("allowed")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void auditSearchRequiresBothTimeBounds() throws Exception {
        mockMvc.perform(get("/api/access/audit/v1/tenants/school-a/events"
                        + "?occurredTo=2026-12-01T00:00:00Z&page=0&size=25")
                        .header("Authorization", bearer("allowed")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void auditSearchAllowsAllEventTypesWhenEventTypeIsOmitted() throws Exception {
        when(auditService.search(eq("school-a"), any(AccessAuditEventQuery.class)))
                .thenReturn(new AccessSecurityAuditPageVO(0, 0, 25, List.of()));

        mockMvc.perform(get("/api/access/audit/v1/tenants/school-a/events"
                        + "?occurredFrom=2026-11-30T00:00:00Z&occurredTo=2026-12-01T00:00:00Z&page=0&size=25")
                        .header("Authorization", bearer("allowed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        verify(auditService).search(eq("school-a"), any(AccessAuditEventQuery.class));
    }

    private String bearer(String token) {
        when(accessJwtDecoder.decode(token)).thenReturn(jwt(token));
        return "Bearer " + token;
    }

    private static Jwt jwt(String token) {
        String azp = "wrong-client".equals(token) ? "some-other-service" : "phase7-audit-reader";
        String scope = "wrong-scope".equals(token) ? "onecard.access.other" : SCOPE;
        String tenant = "wrong-tenant".equals(token) ? "school-b" : "school-a";
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(azp).claim("azp", azp)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }
}
