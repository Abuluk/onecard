package com.onecard.clearing.config;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class ClearingUserAuthorization {
    private final List<String> allowedClients;
    private final String requiredRole;
    private final String requiredScope;

    ClearingUserAuthorization(List<String> allowedClients, String requiredRole, String requiredScope) {
        this.allowedClients = allowedClients;
        this.requiredRole = requiredRole;
        this.requiredScope = requiredScope;
    }

    boolean isAllowed(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        Map<String, Object> claims = token.getToken().getClaims();
        Object rolesClaim = claims.get("realm_access");
        if (!(claims.get("sub") instanceof String subject) || subject.isBlank() || subject.length() > 123
                || !(claims.get("sid") instanceof String sessionId) || sessionId.isBlank()
                || !"Bearer".equals(claims.get("typ"))
                || !(claims.get("azp") instanceof String client) || !allowedClients.contains(client)
                || !(claims.get("scope") instanceof String scope)
                || !List.of(scope.split("\\s+")).contains(requiredScope)
                || !(rolesClaim instanceof Map<?, ?> realm)
                || !(realm.get("roles") instanceof Collection<?> roles)) {
            return false;
        }
        return roles.contains(requiredRole);
    }
}
