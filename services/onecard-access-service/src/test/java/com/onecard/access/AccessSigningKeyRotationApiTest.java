package com.onecard.access;

import com.onecard.access.entity.AccessSigningKeyRotation;
import com.onecard.access.service.AccessSigningKeyRotationService;
import com.onecard.access.vo.AccessSigningKeyRotationVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.signing-key-rotation.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "onecard.security.callers.signing-key-rotation-manage=phase7-key-rotation-admin",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessSigningKeyRotationApiTest {

    private static final String SCOPE = "onecard.access.signing-key-rotation.manage";
    private static final String BASE_PATH = "/api/access/management/v1/tenants/school-a/signing-key-rotations";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private AccessSigningKeyRotationService rotationService;

    @Test
    void startsIdempotentRotationAndReturnsItsProgress() throws Exception {
        UUID rotationId = UUID.randomUUID();
        AccessSigningKeyRotationVO response = new AccessSigningKeyRotationVO(rotationId, "access-key-v1",
                "access-key-v2", AccessSigningKeyRotation.Status.PREPARING, 2, 0,
                Instant.parse("2030-01-01T00:00:00Z"), null, null,
                Instant.parse("2029-01-01T00:00:00Z"), Instant.parse("2029-01-01T00:00:00Z"));
        when(rotationService.start("school-a", "rotation-idempotency-001", "security-admin"))
                .thenReturn(response);
        when(rotationService.find("school-a", rotationId)).thenReturn(response);

        mockMvc.perform(post(BASE_PATH).header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "rotation-idempotency-001"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.rotationId").value(rotationId.toString()))
                .andExpect(jsonPath("$.data.status").value("PREPARING"))
                .andExpect(jsonPath("$.data.targetCount").value(2));
        mockMvc.perform(get(BASE_PATH + "/" + rotationId).header("Authorization", bearer("allowed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacementKeyId").value("access-key-v2"));
    }

    @Test
    void restrictsRotationManagementToTheAllowlistedTenantBoundScope() throws Exception {
        mockMvc.perform(post(BASE_PATH).header("Authorization", bearer("wrong-client"))
                        .header("Idempotency-Key", "rotation-idempotency-002"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE_PATH).header("Authorization", bearer("wrong-scope"))
                        .header("Idempotency-Key", "rotation-idempotency-003"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE_PATH.replace("school-a", "school-b"))
                        .header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "rotation-idempotency-004"))
                .andExpect(status().isForbidden());
    }

    private String bearer(String token) {
        when(jwtDecoder.decode(token)).thenReturn(jwt(token));
        return "Bearer " + token;
    }

    private static Jwt jwt(String token) {
        String azp = "wrong-client".equals(token) ? "other-client" : "phase7-key-rotation-admin";
        String scope = "wrong-scope".equals(token) ? "onecard.access.audit.read" : SCOPE;
        String tenant = "wrong-tenant".equals(token) ? "school-b" : "school-a";
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject("security-admin").claim("azp", azp)
                .claim("tenant_id", tenant).claim("scope", scope).claim("operator_id", "security-admin")
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }
}
