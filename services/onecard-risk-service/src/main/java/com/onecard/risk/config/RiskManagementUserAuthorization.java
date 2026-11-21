package com.onecard.risk.config;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class RiskManagementUserAuthorization {
    private final List<String> clients;
    private final String role;

    RiskManagementUserAuthorization(List<String> clients, String role) {
        this.clients = clients;
        this.role = role;
    }

    boolean isAllowed(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        var claims = token.getToken().getClaims();
        return claims.get("sub") instanceof String user && !user.isBlank() && user.length() <= 123
                && claims.get("azp") instanceof String client && !client.isBlank() && clients.contains(client)
                && claims.get("sid") instanceof String session && !session.isBlank()
                && "Bearer".equals(claims.get("typ"))
                && claims.get("scope") instanceof String scopes
                && List.of(scopes.split("\\s+")).contains("onecard.risk.rules.manage")
                && claims.get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof Collection<?> roles
                && role != null && !role.isBlank() && roles.contains(role);
    }
}
