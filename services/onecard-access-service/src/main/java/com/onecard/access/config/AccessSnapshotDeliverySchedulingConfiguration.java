package com.onecard.access.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "onecard.access.snapshot.delivery.enabled", havingValue = "true")
public class AccessSnapshotDeliverySchedulingConfiguration {
}
