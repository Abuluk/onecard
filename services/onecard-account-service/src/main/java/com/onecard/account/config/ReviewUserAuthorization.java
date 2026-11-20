package com.onecard.account.config;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class ReviewUserAuthorization {
    private final List<String> allowedClients;
    private final String adminRole;
    private final String scope;

    ReviewUserAuthorization(List<String> allowedClients, String adminRole) {
        this(allowedClients, adminRole, "onecard.account.review");
    }

    ReviewUserAuthorization(List<String> allowedClients, String adminRole, String scope) {
        this.allowedClients = allowedClients;
        this.adminRole = adminRole;
        this.scope = scope;
    }

    boolean isAllowed(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        var claims = token.getToken().getClaims();
        Object subject = claims.get("sub");
        Object client = claims.get("azp");
        Object session = claims.get("sid");
        Object scope = claims.get("scope");
        Object realm = claims.get("realm_access");
        if (!(subject instanceof String user) || user.isBlank() || user.length() > 123
                || !(client instanceof String caller) || caller.isBlank() || !allowedClients.contains(caller)
                || !(session instanceof String sessionId) || sessionId.isBlank()
                || !"Bearer".equals(claims.get("typ"))
                || !(scope instanceof String scopes) || !List.of(scopes.split("\\s+")).contains(this.scope)
                || !(realm instanceof Map<?, ?> access) || !(access.get("roles") instanceof Collection<?> roles)) {
            return false;
        }
        return adminRole != null && !adminRole.isBlank() && roles.contains(adminRole);
    }
}
