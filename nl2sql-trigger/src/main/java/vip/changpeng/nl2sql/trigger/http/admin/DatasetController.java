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
import vip.changpeng.nl2sql.api.dto.admin.DatasetSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.dataset.IDatasetCase;

import java.util.List;

/** 数据集登记信息管理（增删改查）。 */
@RestController
@RequestMapping("/api/admin/datasets")
public class DatasetController {

    private final IDatasetCase datasetCase;

    public DatasetController(IDatasetCase datasetCase) {
        this.datasetCase = datasetCase;
    }

    /** 清单：含已停用 */
    @GetMapping
    @RequirePerm("nl2sql:dataset:list")
    public AjaxResult<List<DatasetViewDTO>> list(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetCase.list(actingTenantId));
    }

    @GetMapping("/{code}")
    @RequirePerm("nl2sql:dataset:list")
    public AjaxResult<DatasetViewDTO> detail(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetCase.detail(code, actingTenantId));
    }

    @PostMapping
    @RequirePerm("nl2sql:dataset:add")
    public AjaxResult<DatasetViewDTO> create(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody DatasetSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(datasetCase.create(actingTenantId, dto));
    }

    /** 更新名称 / 所属数据源 / 状态；编码不可改 */
    @PutMapping("/{code}")
    @RequirePerm("nl2sql:dataset:edit")
    public AjaxResult<DatasetViewDTO> update(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody DatasetSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(datasetCase.update(code, actingTenantId, dto));
    }

    /** 停用（不是物理删除）。 */
    @DeleteMapping("/{code}")
    @RequirePerm("nl2sql:dataset:remove")
    public AjaxResult<DatasetViewDTO> disable(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetCase.disable(code, actingTenantId));
    }
}
