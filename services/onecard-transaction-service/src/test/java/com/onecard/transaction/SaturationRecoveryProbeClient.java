package com.onecard.transaction;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "service-saturation-probe", url = "${service.auth-test-target-url}")
interface SaturationRecoveryProbeClient {
    @GetMapping("/")
    String probe();
}
