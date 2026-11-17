package com.onecard.common;

import com.onecard.common.exception.GlobalExceptionHandler;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import jakarta.servlet.Filter;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import(GlobalExceptionHandler.class)
public class OneCardCommonAutoConfiguration {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 2)
    Filter traceparentResponseFilter(Tracer tracer, Propagator propagator) {
        return new TraceparentResponseFilter(tracer, propagator);
    }

    @Bean
    MeterFilter approvedMetricFilter() {
        return MeterFilter.denyUnless(OneCardCommonAutoConfiguration::isApprovedMetric);
    }

    private static boolean isApprovedMetric(Meter.Id id) {
        String name = id.getName();
        return name.equals("http.server.requests")
                || name.equals("http.client.requests")
                || name.startsWith("jvm.")
                || name.startsWith("process.")
                || name.startsWith("system.cpu.")
                || name.equals("hikaricp.connections.active")
                || name.equals("hikaricp.connections.idle")
                || name.equals("hikaricp.connections.pending")
                || name.equals("hikaricp.connections.max")
                || name.equals("hikaricp.connections.min")
                || name.equals("hikaricp.connections.timeout")
                || name.equals("hikaricp.connections.acquire")
                || name.equals("hikaricp.connections.usage")
                || name.startsWith("executor.");
    }
}
