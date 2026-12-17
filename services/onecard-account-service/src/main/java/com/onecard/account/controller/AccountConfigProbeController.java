package com.onecard.account.controller;

import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "开发配置探针",
        description = "仅 dev profile 下启用的开发辅助接口，用于确认 Nacos 刷新后的测试配置值。不得用于业务请求或生产部署。")
@Profile("dev")
@RefreshScope
class AccountConfigProbeController {

    private final String value;

    AccountConfigProbeController(@Value("${onecard.dev.config-probe.value:unset}") String value) {
        this.value = value;
    }

    @GetMapping("/internal/dev/config-probe")
    @Operation(
            summary = "读取开发配置探针值",
            description = "用途：验证开发环境动态配置是否已加载或刷新。使用：dev profile 下 GET 此接口，读取 onecard.dev.config-probe.value。该端点仅用于本地/开发配置验证。")
    Map<String, String> readConfigProbeValue() {
        return Map.of("value", value);
    }
}
