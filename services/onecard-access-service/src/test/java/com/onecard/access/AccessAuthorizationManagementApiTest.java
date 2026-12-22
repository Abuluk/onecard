package com.onecard.access;

import com.onecard.access.service.AccessAuthorizationService;
import com.onecard.access.vo.AccessCardVO;
import com.onecard.access.vo.AccessOverviewVO;
import com.onecard.access.vo.AccessPersonVO;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.door-policy.management.enabled=true",
        "onecard.access.door-policy.browser-admin.enabled=true",
        "onecard.access.door-policy.browser-admin.tenant-id=school-a",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-api",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessAuthorizationManagementApiTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder accessJwtDecoder;

    @MockitoBean
    private AccessAuthorizationService service;

    @Test
    void browserAdministratorCanUpdatePersonnelAndCardAndReadOverview() throws Exception {
        when(service.updatePerson(eq("school-a"), eq("person-1"), any()))
                .thenReturn(new AccessPersonVO("person-1", "standalone", "林知远", "CS", "学生",
                        "ACTIVE", "ACTIVE", 1, 1));
        when(service.updateCard(eq("school-a"), eq("person-1"), eq("card-1"), any()))
                .thenReturn(new AccessCardVO("card-1", "person-1", "•••• 2086", "campus", "ACTIVE",
                        Instant.parse("2026-01-01T00:00:00Z"), null));

        mockMvc.perform(put("/api/access/management/v1/tenants/school-a/personnel/person-1")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"personId\":\"person-1\",\"displayName\":\"林知远\","
                                + "\"departmentCode\":\"CS\",\"personnelType\":\"学生\","
                                + "\"employmentStatus\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("林知远"));

        mockMvc.perform(put("/api/access/management/v1/tenants/school-a/personnel/person-1/cards/card-1")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maskedNumber\":\"•••• 2086\",\"issuer\":\"campus\","
                                + "\"validFrom\":\"2026-01-01T00:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cardId").value("card-1"));

        verify(service).updatePerson(eq("school-a"), eq("person-1"), any());
        verify(service).updateCard(eq("school-a"), eq("person-1"), eq("card-1"), any());
    }

    @Test
    void browserAdministratorCanReadOverviewForTheConfiguredTenant() throws Exception {
        Instant from = Instant.parse("2026-12-21T00:00:00Z");
        Instant to = Instant.parse("2026-12-22T00:00:00Z");
        when(service.overview("school-a", from, to)).thenReturn(new AccessOverviewVO(from, to, 12, 10, 2, 45, 3));

        mockMvc.perform(get("/api/access/management/v1/tenants/school-a/overview")
                        .header("Authorization", bearer())
                        .param("occurredFrom", from.toString())
                        .param("occurredTo", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDoors").value(12))
                .andExpect(jsonPath("$.data.acceptedEvents").value(45));
    }

    private String bearer() {
        String token = "access-admin";
        Instant now = Instant.now();
        when(accessJwtDecoder.decode(token)).thenReturn(Jwt.withTokenValue(token).header("alg", "none")
                .subject("access-admin").audience(java.util.List.of("onecard-api"))
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of("onecard-access-admin")))
                .issuedAt(now).expiresAt(now.plusSeconds(300)).build());
        return "Bearer " + token;
    }
}
