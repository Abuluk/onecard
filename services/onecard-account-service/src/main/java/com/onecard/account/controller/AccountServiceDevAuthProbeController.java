package com.onecard.account.controller;

import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "开发服务鉴权探针",
        description = "仅 dev profile 且 onecard.dev.service-auth-probe.enabled=true 时启用，用于联调服务间 OAuth2 客户端身份，不承载业务数据。")
@Profile("dev")
@ConditionalOnProperty(name = "onecard.dev.service-auth-probe.enabled", havingValue = "true")
class AccountServiceDevAuthProbeController {

    @GetMapping("/internal/dev/service-auth-probe")
    @Operation(
            summary = "验证服务间身份",
            description = "用途：确认服务间请求已通过账户服务资源服务器认证。使用：开发联调时由已授权 OAuth2 客户端携带 bearer token 请求，成功返回 authenticated。仅在 dev profile 和服务鉴权探针开关开启时存在。")
    Map<String, String> verifyServiceAuthentication() {
        return Map.of("status", "authenticated");
    }
}
