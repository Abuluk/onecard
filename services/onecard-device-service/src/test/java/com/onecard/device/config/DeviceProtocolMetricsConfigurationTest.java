package com.onecard.device.config;

import com.onecard.device.filter.DeviceProtocolMetricsFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceProtocolMetricsConfigurationTest {

    @Test
    void registersMetricsBeforeSecurityForDeviceRequestsOnly() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(meterRegistry);
        var registration = new DeviceProtocolMetricsConfiguration()
                .deviceProtocolMetricsFilter(provider);

        assertThat(registration.getFilter()).isInstanceOf(DeviceProtocolMetricsFilter.class);
        assertThat(registration.getUrlPatterns()).containsExactly("/api/device/*");
        assertThat(registration.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }
}
