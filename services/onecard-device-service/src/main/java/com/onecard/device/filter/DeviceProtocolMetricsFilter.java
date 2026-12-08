package com.onecard.device.filter;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class DeviceProtocolMetricsFilter extends OncePerRequestFilter {

    private final ObjectProvider<MeterRegistry> meterRegistry;

    public DeviceProtocolMetricsFilter(ObjectProvider<MeterRegistry> meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (request.getRequestURI().startsWith("/api/device/")) {
                String route = route(request.getRequestURI());
                String status = statusClass(response.getStatus());
                MeterRegistry registry = meterRegistry.getIfAvailable();
                if (registry != null) {
                    registry.counter("onecard_device_http_requests_total", "route", route,
                            "status", status, "method", method(request.getMethod())).increment();
                    if (response.getStatus() >= 400) {
                        registry.counter("onecard_device_inbound_rejections_total", "route", route,
                                "status", status).increment();
                    }
                    if (response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED
                            || response.getStatus() == HttpServletResponse.SC_FORBIDDEN) {
                        registry.counter("onecard_device_authentication_rejections_total", "route", route)
                                .increment();
                    }
                }
            }
        }
    }

    private static String route(String path) {
        if (path.endsWith("/activation")) return "activation";
        if (path.endsWith("/debits")) return "debits";
        if (path.contains("/transactions/") && path.endsWith("/status")) return "transaction-status";
        if (path.endsWith("/offline-policy")) return "offline-policy";
        if (path.endsWith("/events")) return "events";
        if (path.endsWith("/heartbeat")) return "heartbeat";
        if (path.contains("/commands")) return "commands";
        if (path.contains("/shadow")) return "shadow";
        if (path.contains("/management/")) return "management";
        if (path.contains("/internal/")) return "internal";
        return "other";
    }

    private static String statusClass(int status) {
        return status >= 500 ? "5xx" : status >= 400 ? "4xx" : status >= 300 ? "3xx" : "2xx";
    }

    private static String method(String method) {
        return switch (method) {
            case "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS" -> method;
            default -> "OTHER";
        };
    }
}
