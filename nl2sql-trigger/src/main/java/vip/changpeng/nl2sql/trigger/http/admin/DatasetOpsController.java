package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.DatasetCacheStatusDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetReindexDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetValidateDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.dataset.IDatasetOpsCase;

/** 数据集运维：自检与重建索引。 */
@RestController
@RequestMapping("/api/admin/datasets")
public class DatasetOpsController {

    private final IDatasetOpsCase datasetOpsCase;

    public DatasetOpsController(IDatasetOpsCase datasetOpsCase) {
        this.datasetOpsCase = datasetOpsCase;
    }

    /** 跑一遍语义层自检，只读。 */
    @PostMapping("/{code}/validate")
    @RequirePerm("nl2sql:dataset:list")
    public AjaxResult<DatasetValidateDTO> validate(
            @PathVariable("code") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetOpsCase.validate(datasetCode, actingTenantId));
    }

    /** 重建索引。 */
    @PostMapping("/{code}/reindex")
    @RequirePerm("nl2sql:dataset:reindex")
    public AjaxResult<DatasetReindexDTO> reindex(
            @PathVariable("code") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetOpsCase.reindex(datasetCode, actingTenantId));
    }

    /** 查计划缓存现状，只读。 */
    @GetMapping("/{code}/cache-status")
    @RequirePerm("nl2sql:dataset:list")
    public AjaxResult<DatasetCacheStatusDTO> cacheStatus(
            @PathVariable("code") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(datasetOpsCase.cacheStatus(datasetCode, actingTenantId));
    }
}
