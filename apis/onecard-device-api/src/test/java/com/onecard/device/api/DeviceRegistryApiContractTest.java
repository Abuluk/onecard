package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceRegistryVO;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.lang.reflect.Method;
import static org.assertj.core.api.Assertions.assertThat;

class DeviceRegistryApiContractTest {

    @Test
    void registryLookupUsesPrivateVersionedPathAndExplicitFallback() throws Exception {
        FeignClient client = DeviceRegistryApi.class.getAnnotation(FeignClient.class);

        assertThat(client.name()).isEqualTo("onecard-device-service");
        assertThat(client.path()).isEqualTo("/api/device/internal/v1/tenants");
        assertThat(client.fallbackFactory()).isEqualTo(DeviceRegistryClientFallbackFactory.class);
        assertThat(client.configuration()).contains(DeviceRegistryFeignConfiguration.class);

        Method lookup = DeviceRegistryApi.class.getMethod("getDevice", String.class, String.class);
        assertThat(lookup.getAnnotation(GetMapping.class).value()).containsExactly("/{tenantId}/devices/{terminalId}");
        assertThat(lookup.getGenericReturnType().getTypeName())
                .contains(Result.class.getName(), DeviceRegistryVO.class.getName());
        assertThat(lookup.getParameterAnnotations()[0]).anyMatch(annotation ->
                annotation instanceof PathVariable pathVariable && "tenantId".equals(pathVariable.value()));
        assertThat(lookup.getParameterAnnotations()[1]).anyMatch(annotation ->
                annotation instanceof PathVariable pathVariable && "terminalId".equals(pathVariable.value()));
    }

    @Test
    void fallbackKeepsRegistryResultUnavailable() {
        DeviceRegistryApi fallback = new DeviceRegistryClientFallbackFactory()
                .create(new IllegalStateException("test failure"));

        Result<DeviceRegistryVO> result = fallback.getDevice("tenant-a", "terminal-1");

        assertThat(result.code()).isEqualTo("DEVICE_UNAVAILABLE");
        assertThat(result.data()).isNull();

        Result<ControllerAccessCapabilityVO> capabilityResult = fallback.getAccessCapability("tenant-a", "terminal-1");
        assertThat(capabilityResult.code()).isEqualTo("DEVICE_UNAVAILABLE");
        assertThat(capabilityResult.data()).isNull();
    }

    @Test
    void capabilityLookupUsesThePrivateTenantBoundEndpoint() throws Exception {
        Method lookup = DeviceRegistryApi.class.getMethod("getAccessCapability", String.class, String.class);

        assertThat(lookup.getAnnotation(GetMapping.class).value())
                .containsExactly("/{tenantId}/devices/{terminalId}/access-capability");
        assertThat(lookup.getGenericReturnType().getTypeName())
                .contains(Result.class.getName(), ControllerAccessCapabilityVO.class.getName());
        assertThat(lookup.getParameterAnnotations()[0]).anyMatch(annotation ->
                annotation instanceof PathVariable pathVariable && "tenantId".equals(pathVariable.value()));
        assertThat(lookup.getParameterAnnotations()[1]).anyMatch(annotation ->
                annotation instanceof PathVariable pathVariable && "terminalId".equals(pathVariable.value()));
    }
}
