package com.onecard.access.controller;

import com.onecard.access.dto.CardStatusDTO;
import com.onecard.access.dto.DoorRetirementDTO;
import com.onecard.access.dto.DoorGroupDTO;
import com.onecard.access.dto.DoorGroupDoorSetDTO;
import com.onecard.access.dto.DoorGroupMemberDTO;
import com.onecard.access.dto.DoorGroupQuery;
import com.onecard.access.dto.PersonnelCardDTO;
import com.onecard.access.dto.PersonnelDTO;
import com.onecard.access.dto.PersonnelCardUpdateDTO;
import com.onecard.access.dto.PersonnelQuery;
import com.onecard.access.dto.PersonnelStatusDTO;
import com.onecard.access.service.AccessAuthorizationService;
import com.onecard.access.vo.AccessCardVO;
import com.onecard.access.vo.AccessPersonPageVO;
import com.onecard.access.vo.AccessPersonVO;
import com.onecard.access.vo.DoorGroupPageVO;
import com.onecard.access.vo.DoorGroupVO;
import com.onecard.access.vo.AccessOverviewVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.time.Instant;

@RestController
@Validated
@Tag(name = "门禁人员、卡片与门组", description = "独立门禁部署使用的最小人员目录、opaque 卡片引用和门组授权关系。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
public class AccessAuthorizationController {

    private final AccessAuthorizationService service;

    public AccessAuthorizationController(AccessAuthorizationService service) {
        this.service = service;
    }

    @GetMapping("/door-groups")
    @Operation(summary = "分页查询门组")
    public Result<DoorGroupPageVO> listGroups(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(required = false) @Size(max = 128) String search,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.listGroups(tenantId, new DoorGroupQuery(search, active, page, size)));
    }

    @PostMapping("/door-groups")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "创建门组")
    public Result<DoorGroupVO> createGroup(@PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId, @Valid @RequestBody DoorGroupDTO request) {
        return Result.success(service.createGroup(tenantId, request));
    }

    @GetMapping("/door-groups/{groupId}")
    @Operation(summary = "查询门组详情")
    public Result<DoorGroupVO> getGroup(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId) {
        return Result.success(service.getGroup(tenantId, groupId));
    }

    @PutMapping("/door-groups/{groupId}")
    @Operation(summary = "更新门组")
    public Result<DoorGroupVO> updateGroup(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId,
            @Valid @RequestBody DoorGroupDTO request) {
        return Result.success(service.updateGroup(tenantId, groupId, request));
    }

    @PostMapping("/door-groups/{groupId}/retirement")
    @Operation(summary = "退役门组")
    public Result<Void> retireGroup(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId) {
        service.retireGroup(tenantId, groupId);
        return Result.success(null);
    }

    @PutMapping("/door-groups/{groupId}/doors")
    @Operation(summary = "替换门组关联门点")
    public Result<DoorGroupVO> replaceDoors(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId,
            @Valid @RequestBody DoorGroupDoorSetDTO request) {
        return Result.success(service.replaceDoors(tenantId, groupId, request));
    }

    @GetMapping("/door-groups/{groupId}/members")
    @Operation(summary = "查询门组成员")
    public Result<List<AccessPersonVO>> listMembers(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId) {
        return Result.success(service.listMembers(tenantId, groupId));
    }

    @PostMapping("/door-groups/{groupId}/members")
    @Operation(summary = "添加门组成员")
    public Result<Void> addMember(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId,
            @Valid @RequestBody DoorGroupMemberDTO request) {
        service.addMember(tenantId, groupId, request);
        return Result.success(null);
    }

    @DeleteMapping("/door-groups/{groupId}/members/{personId}")
    @Operation(summary = "移除门组成员")
    public Result<Void> removeMember(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String groupId,
            @PathVariable @NotBlank @Size(max = 128) String personId) {
        service.removeMember(tenantId, groupId, personId);
        return Result.success(null);
    }

    @GetMapping("/personnel")
    @Operation(summary = "分页查询门禁人员")
    public Result<AccessPersonPageVO> listPeople(@PathVariable @NotBlank @Size(max = 64) String tenantId,
            @RequestParam(required = false) @Size(max = 128) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.listPeople(tenantId, new PersonnelQuery(search, status, page, size)));
    }

    @PostMapping("/personnel")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "创建独立门禁人员")
    public Result<AccessPersonVO> createPerson(@PathVariable @NotBlank @Size(max = 64) String tenantId, @Valid @RequestBody PersonnelDTO request) {
        return Result.success(service.createPerson(tenantId, request));
    }

    @GetMapping("/personnel/{personId}")
    @Operation(summary = "查询门禁人员")
    public Result<AccessPersonVO> getPerson(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String personId) {
        return Result.success(service.getPerson(tenantId, personId));
    }

    @PatchMapping("/personnel/{personId}/status")
    @Operation(summary = "变更门禁人员状态")
    public Result<Void> updatePersonStatus(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String personId,
            @Valid @RequestBody PersonnelStatusDTO request) {
        service.updatePersonStatus(tenantId, personId, request);
        return Result.success(null);
    }

    @PutMapping("/personnel/{personId}")
    @Operation(summary = "修改独立门禁人员")
    public Result<AccessPersonVO> updatePerson(@PathVariable @NotBlank @Size(max = 64) String tenantId,
            @PathVariable @NotBlank @Size(max = 128) String personId, @Valid @RequestBody PersonnelDTO request) {
        return Result.success(service.updatePerson(tenantId, personId, request));
    }

    @GetMapping("/personnel/{personId}/cards")
    @Operation(summary = "查询人员门卡")
    public Result<List<AccessCardVO>> listCards(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String personId) {
        return Result.success(service.listCards(tenantId, personId));
    }

    @PostMapping("/personnel/{personId}/cards")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "增加人员门卡")
    public Result<AccessCardVO> createCard(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String personId,
            @Valid @RequestBody PersonnelCardDTO request) {
        return Result.success(service.createCard(tenantId, personId, request));
    }

    @PatchMapping("/personnel/{personId}/cards/{cardId}/status")
    @Operation(summary = "变更门卡状态")
    public Result<Void> updateCardStatus(@PathVariable @NotBlank @Size(max = 64) String tenantId, @PathVariable @NotBlank @Size(max = 128) String personId,
            @PathVariable @NotBlank @Size(max = 128) String cardId, @Valid @RequestBody CardStatusDTO request) {
        service.updateCardStatus(tenantId, personId, cardId, request);
        return Result.success(null);
    }

    @PutMapping("/personnel/{personId}/cards/{cardId}")
    @Operation(summary = "修改人员门卡资料")
    public Result<AccessCardVO> updateCard(@PathVariable @NotBlank @Size(max = 64) String tenantId,
            @PathVariable @NotBlank @Size(max = 128) String personId,
            @PathVariable @NotBlank @Size(max = 128) String cardId, @Valid @RequestBody PersonnelCardUpdateDTO request) {
        return Result.success(service.updateCard(tenantId, personId, cardId, request));
    }

    @GetMapping("/overview")
    @Operation(summary = "查询门禁概况")
    public Result<AccessOverviewVO> overview(@PathVariable @NotBlank @Size(max = 64) String tenantId,
            @RequestParam Instant occurredFrom, @RequestParam Instant occurredTo) {
        if (!occurredTo.isAfter(occurredFrom)) throw new IllegalArgumentException("Overview end time must be after start time");
        return Result.success(service.overview(tenantId, occurredFrom, occurredTo));
    }
}
