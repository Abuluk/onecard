package com.onecard.device.filter;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceProtocolMetricsFilterTest {

    @Test
    void countsAuthenticationAndInboundRejectionsWithBoundedRouteTags() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(registry);
        DeviceProtocolMetricsFilter filter = new DeviceProtocolMetricsFilter(provider);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/device/v1/events");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                ((MockHttpServletResponse) servletResponse).setStatus(401));

        assertThat(registry.get("onecard_device_authentication_rejections_total")
                .tag("route", "events").counter().count()).isEqualTo(1);
        assertThat(registry.get("onecard_device_inbound_rejections_total")
                .tag("route", "events").tag("status", "4xx").counter().count()).isEqualTo(1);
        assertThat(registry.get("onecard_device_http_requests_total")
                .tag("route", "events").tag("status", "4xx").tag("method", "POST")
                .counter().count()).isEqualTo(1);
    }

    @Test
    void normalizesUnrecognizedMethodsToKeepMetricCardinalityBounded() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(registry);
        DeviceProtocolMetricsFilter filter = new DeviceProtocolMetricsFilter(provider);
        MockHttpServletRequest request = new MockHttpServletRequest("CUSTOM-DEVICE-METHOD",
                "/api/device/v1/events");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> { });

        assertThat(registry.get("onecard_device_http_requests_total")
                .tag("route", "events").tag("status", "2xx").tag("method", "OTHER")
                .counter().count()).isEqualTo(1);
    }

    @Test
    void groupsSignedDebitStatusReadsUnderOneMetricRoute() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(registry);
        DeviceProtocolMetricsFilter filter = new DeviceProtocolMetricsFilter(provider);
        MockHttpServletRequest request = new MockHttpServletRequest("GET",
                "/api/device/v1/tenants/school-a/devices/counter-1/transactions/"
                        + "44444444-4444-4444-8444-444444444444/status");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> { });

        assertThat(registry.get("onecard_device_http_requests_total")
                .tag("route", "transaction-status").tag("status", "2xx").tag("method", "GET")
                .counter().count()).isEqualTo(1);
    }
}
