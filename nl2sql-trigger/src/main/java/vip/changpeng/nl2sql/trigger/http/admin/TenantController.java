package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.TenantSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.TenantViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.TenantStatusDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.tenant.ITenantCase;

import java.util.List;

/** 租户管理。 */
@lombok.extern.slf4j.Slf4j
@RestController
@RequestMapping("/api/admin/tenants")
public class TenantController {

    private static final String WHAT = "租户管理";

    private final ITenantCase tenantCase;

    public TenantController(ITenantCase tenantCase) {
        this.tenantCase = tenantCase;
    }

    /** 清单：带用量，供"哪个租户快满了"的判断 */
    @RequirePerm("nl2sql:tenant:list")
    @GetMapping
    public AjaxResult<List<TenantViewDTO>> list() {
        AdminActor.requireSuperAdmin(WHAT);
        return AjaxResult.success(tenantCase.list());
    }

    @RequirePerm("nl2sql:tenant:list")
    @GetMapping("/{id}")
    public AjaxResult<TenantViewDTO> detail(@PathVariable("id") long id) {
        AdminActor.requireSuperAdmin(WHAT);
        return AjaxResult.success(tenantCase.detail(id));
    }

    /** 新建。 */
    @RequirePerm("nl2sql:tenant:add")
    @PostMapping
    public AjaxResult<TenantViewDTO> create(@Valid @RequestBody TenantSaveDTO dto) {
        AdminActor.requireSuperAdmin(WHAT);
        return AjaxResult.success(tenantCase.create(dto));
    }

    /** 改配置。 */
    @RequirePerm("nl2sql:tenant:edit")
    @PutMapping("/{id}")
    public AjaxResult<TenantViewDTO> update(@PathVariable("id") long id,
                                            @Valid @RequestBody TenantSaveDTO dto) {
        AdminActor.requireSuperAdmin(WHAT);
        return AjaxResult.success(tenantCase.update(id, dto));
    }

    /** 启停。 */
    @RequirePerm("nl2sql:tenant:edit")
    @PutMapping("/{id}/status")
    public AjaxResult<TenantViewDTO> updateStatus(@PathVariable("id") long id,
                                                  @Valid @RequestBody TenantStatusDTO dto) {
        AdminActor.requireSuperAdmin(WHAT);
        return AjaxResult.success(tenantCase.updateStatus(id, dto.getStatus()));
    }

    /** 停用租户（{@code DELETE /api/admin/tenants/{id}}）。 */
    @RequirePerm("nl2sql:tenant:remove")
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    public AjaxResult<TenantViewDTO> deactivate(
            @PathVariable("id") long id) {
        AdminActor.requireSuperAdmin(WHAT);
        // 取枚举的 code 而不是写字面量 "1"：租户状态的取值只有一个来源
        TenantViewDTO view = tenantCase.updateStatus(id,
                vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO.DISABLED.getCode());
        log.warn("租户按 DELETE 语义停用: id={}", id);
        return AjaxResult.success(view, "已停用（租户不做物理删除：名下数据与日志仍归属它）");
    }
}
