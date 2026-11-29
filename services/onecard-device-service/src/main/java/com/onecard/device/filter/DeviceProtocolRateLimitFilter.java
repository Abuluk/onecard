package com.onecard.device.filter;

import com.onecard.common.result.Result;
import com.onecard.device.security.DeviceProtocolRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;

@Component
@ConditionalOnProperty(name = "onecard.device.protocol.rate-limit.enabled", havingValue = "true")
public class DeviceProtocolRateLimitFilter extends OncePerRequestFilter {

    private final DeviceProtocolRateLimiter rateLimiter;
    private final JsonMapper jsonMapper;

    public DeviceProtocolRateLimitFilter(DeviceProtocolRateLimiter rateLimiter, JsonMapper jsonMapper) {
        this.rateLimiter = rateLimiter;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String[] identity = deviceIdentity(request.getRequestURI());
        if (identity == null || rateLimiter.tryAcquire(identity[0], identity[1], Instant.now())) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", "1");
        response.setContentType("application/json");
        response.getWriter().write(jsonMapper.writeValueAsString(Result.failure("RATE_LIMITED",
                "Device request rate exceeds its configured budget")));
    }

    private static String[] deviceIdentity(String path) {
        String prefix = "/api/device/v1/tenants/";
        if (!path.startsWith(prefix)) return null;
        String remainder = path.substring(prefix.length());
        String[] parts = remainder.split("/", -1);
        if (parts.length < 4 || parts[0].isBlank() || parts[2].isBlank()) return null;
        return new String[]{parts[0], parts[2]};
    }
}
