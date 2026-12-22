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
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.meta.IMetaMetricCase;

import java.util.List;

/** 指标维护接口。 */
@RestController
@RequestMapping("/api/admin/meta/metrics")
public class MetaMetricController {

    private final IMetaMetricCase metaMetricCase;

    public MetaMetricController(IMetaMetricCase metaMetricCase) {
        this.metaMetricCase = metaMetricCase;
    }

    @GetMapping
    @RequirePerm("nl2sql:meta:view")
    public AjaxResult<List<MetaMetricViewDTO>> list(
            @RequestParam("datasetCode") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(metaMetricCase.list(datasetCode, actingTenantId));
    }

    @PostMapping
    @RequirePerm("nl2sql:meta:edit")
    public AjaxResult<MetaMetricSaveResultDTO> create(
            @RequestParam("datasetCode") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody MetaMetricSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metaMetricCase.create(datasetCode, actingTenantId, dto));
    }

    @PutMapping("/{code}")
    @RequirePerm("nl2sql:meta:edit")
    public AjaxResult<MetaMetricSaveResultDTO> update(
            @RequestParam("datasetCode") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @PathVariable("code") String code,
            @Valid @RequestBody MetaMetricSaveDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metaMetricCase.update(datasetCode, actingTenantId, code, dto));
    }

    /** 归档（软删）。 */
    @DeleteMapping("/{code}")
    @RequirePerm("nl2sql:meta:edit")
    public AjaxResult<Void> archive(
            @RequestParam("datasetCode") String datasetCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @PathVariable("code") String code) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        metaMetricCase.archive(datasetCode, actingTenantId, code);
        return AjaxResult.success(null);
    }
}
