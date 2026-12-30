package com.onecard.account.controller;

import com.onecard.account.dto.HandleSelfServiceRequestDTO;
import com.onecard.account.service.SelfServiceHandlingService;
import com.onecard.account.vo.AdminSelfServiceRequestPageVO;
import com.onecard.account.vo.AdminSelfServiceRequestVO;
import com.onecard.account.vo.SelfServiceHandlingEntryVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/v1/admin/service-requests")
@Tag(name = "自助申请办理")
@SecurityRequirement(name = "bearerAuth")
public class AdminSelfServiceRequestController {
    private final SelfServiceHandlingService handling;

    public AdminSelfServiceRequestController(SelfServiceHandlingService handling) {
        this.handling = handling;
    }

    @GetMapping
    @Operation(summary = "分页查询自助申请", description = "仅管理员可查询。可按编号精确查找，否则按受理状态筛选，按申请时间倒序分页。")
    public Result<AdminSelfServiceRequestPageVO> list(
            @RequestParam(required = false) @Pattern(regexp = "RECEIVED|PENDING_VERIFICATION|VERIFIED|REJECTED|COMPLETED") String status,
            @RequestParam(required = false) UUID requestId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(100) int size) {
        return Result.success(handling.list(status, requestId, page, size));
    }

    @GetMapping("/{requestId}/actions")
    @Operation(summary = "查询申请办理记录", description = "仅管理员可查询。返回柜台动作、记录人员、说明和时间。")
    public Result<List<SelfServiceHandlingEntryVO>> history(@PathVariable UUID requestId) {
        return Result.success(handling.history(requestId));
    }

    @PostMapping("/{requestId}/actions")
    @Operation(summary = "办理自助申请", description = "管理员记录柜台核验或驳回。预约当天已核验后可登记并绑定实体卡。重试使用相同 operationId。")
    public Result<AdminSelfServiceRequestVO> handle(@PathVariable UUID requestId,
            @Valid @RequestBody HandleSelfServiceRequestDTO command, JwtAuthenticationToken authentication) {
        return Result.success(handling.handle(requestId, command, "user:" + authentication.getToken().getSubject()));
    }
}
