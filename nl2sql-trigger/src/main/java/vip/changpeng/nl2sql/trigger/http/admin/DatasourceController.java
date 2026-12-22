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
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.ConnectionProbeResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceProbeDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.datasource.IDatasourceCase;

import java.util.List;

/** 数据源管理。 */
@RestController
@RequestMapping("/api/admin/datasources")
public class DatasourceController {

    private final IDatasourceCase datasourceCase;

    public DatasourceController(IDatasourceCase datasourceCase) {
        this.datasourceCase = datasourceCase;
    }

    /** 清单：含已停用 */
    @GetMapping
    @RequirePerm("nl2sql:datasource:list")
    public AjaxResult<List<DatasourceViewDTO>> list(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasourceCase.list(actingTenantId));
    }

    @GetMapping("/{code}")
    @RequirePerm("nl2sql:datasource:list")
    public AjaxResult<DatasourceViewDTO> detail(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasourceCase.detail(code, actingTenantId));
    }

    @PostMapping
    @RequirePerm("nl2sql:datasource:add")
    public AjaxResult<DatasourceViewDTO> create(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody DatasourceSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(datasourceCase.create(actingTenantId, dto));
    }

    /** 更新配置。 */
    @PutMapping("/{code}")
    @RequirePerm("nl2sql:datasource:edit")
    public AjaxResult<DatasourceViewDTO> update(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody DatasourceSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(datasourceCase.update(code, actingTenantId, dto));
    }

    /** 停用（不是物理删除）。 */
    @DeleteMapping("/{code}")
    @RequirePerm("nl2sql:datasource:remove")
    public AjaxResult<DatasourceViewDTO> disable(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasourceCase.disable(code, actingTenantId));
    }

    /** 试连一组还没落库的参数。 */
    @PostMapping("/test")
    @RequirePerm("nl2sql:datasource:test")
    public AjaxResult<ConnectionProbeResultDTO> probe(@RequestBody DatasourceProbeDTO dto) {
        return AjaxResult.success(datasourceCase.probe(dto));
    }

    /** 试连库里已存的配置（密码由服务端解密，不回显、不落日志）。 */
    @PostMapping("/{code}/test")
    @RequirePerm("nl2sql:datasource:test")
    public AjaxResult<ConnectionProbeResultDTO> probeStored(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasourceCase.probeStored(code, actingTenantId));
    }
}
