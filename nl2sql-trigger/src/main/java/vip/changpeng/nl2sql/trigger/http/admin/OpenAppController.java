package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppQuotaDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSecretDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSelfTestDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppStatusDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.openapi.IOpenAppCase;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.AppChangeVO;

import java.util.List;

/** 开放应用管理：建应用、发凭证、启停、重置密钥、自检、看变更。 */
@RestController
@RequestMapping("/api/admin/apps")
public class OpenAppController {

    private final IOpenAppCase openAppCase;

    public OpenAppController(IOpenAppCase openAppCase) {
        this.openAppCase = openAppCase;
    }

    /** 清单：平台视角看全部租户，其余只看自己 */
    @GetMapping
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<List<OpenAppViewDTO>> list(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.list(actingTenantId));
    }

    /** 配额指示（列表页右上角常驻）。 */
    @GetMapping("/quota")
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<OpenAppQuotaDTO> quota(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.quota(actingTenantId));
    }

    @GetMapping("/{id}")
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<OpenAppViewDTO> detail(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.detail(id, actingTenantId));
    }

    /** 变更记录（详情抽屉第三个 tab）。 */
    /** 调用用量（详情页第一个 tab）。 */
    @GetMapping("/{id}/usage")
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<OpenApiUsageDTO> usage(
            @PathVariable("id") long id,
            @RequestParam(value = "days", required = false) String days,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(openAppCase.usage(id, actingTenantId, days));
    }

    @GetMapping("/{id}/changes")
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<List<AppChangeVO>> changes(
            @PathVariable("id") long id,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.changes(id, actingTenantId, limit));
    }

    /** 创建。 */
    @PostMapping
    @RequirePerm("nl2sql:app:add")
    public AjaxResult<OpenAppSecretDTO> create(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody OpenAppSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(openAppCase.create(actingTenantId, dto));
    }

    @PutMapping("/{id}")
    @RequirePerm("nl2sql:app:edit")
    public AjaxResult<OpenAppViewDTO> update(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody OpenAppSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(openAppCase.update(id, actingTenantId, dto));
    }

    /** 启用 / 停用。 */
    @PutMapping("/{id}/status")
    @RequirePerm("nl2sql:app:status")
    public AjaxResult<OpenAppViewDTO> updateStatus(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody OpenAppStatusDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(openAppCase.updateStatus(id, actingTenantId, dto.getStatus()));
    }

    /** 重置密钥。 */
    @PostMapping("/{id}/secret")
    @RequirePerm("nl2sql:app:secret")
    public AjaxResult<OpenAppSecretDTO> resetSecret(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.resetSecret(id, actingTenantId));
    }

    /** 自检：交付前的门禁。 */
    @PostMapping("/{id}/selftest")
    @RequirePerm("nl2sql:app:list")
    public AjaxResult<OpenAppSelfTestDTO> selfTest(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.selfTest(id, actingTenantId));
    }

    /** 删除（软删）。 */
    @DeleteMapping("/{id}")
    @RequirePerm("nl2sql:app:remove")
    public AjaxResult<OpenAppViewDTO> delete(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(openAppCase.delete(id, actingTenantId));
    }
}
