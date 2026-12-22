package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaValidateResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDiagnosisDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftsAdoptDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaTodoViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricSuggestionDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermBatchAckDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermBatchRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.meta.IIntrospectCase;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.meta.IMetaTodoCase;
import vip.changpeng.nl2sql.cases.meta.IMetricMiningCase;
import vip.changpeng.nl2sql.cases.meta.IObservabilityCase;
import vip.changpeng.nl2sql.cases.meta.ITermCase;

import java.util.List;
import java.util.Map;

/** 语义层编辑器接口：{@code /api/admin/datasets/{code}/meta/}。 */
@RestController
@RequestMapping("/api/admin/datasets/{code}/meta")
public class MetaController {

    private final IMetaSnapshotCase snapshotCase;

    private final IIntrospectCase introspectCase;

    private final IObservabilityCase observabilityCase;

    private final IMetricMiningCase metricMiningCase;

    private final IMetaTodoCase metaTodoCase;

    private final ITermCase termCase;

    public MetaController(IMetaSnapshotCase snapshotCase, IIntrospectCase introspectCase,
                          IObservabilityCase observabilityCase, IMetricMiningCase metricMiningCase,
                          IMetaTodoCase metaTodoCase, ITermCase termCase) {
        this.snapshotCase = snapshotCase;
        this.introspectCase = introspectCase;
        this.observabilityCase = observabilityCase;
        this.metricMiningCase = metricMiningCase;
        this.metaTodoCase = metaTodoCase;
        this.termCase = termCase;
    }

    /** 读整份快照。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping
    public AjaxResult<MetaSnapshotDTO> load(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(snapshotCase.load(code, actingTenantId));
    }

    /** 整份覆盖保存。 */
    @RequirePerm("nl2sql:meta:edit")
    @PutMapping
    public AjaxResult<Map<String, Object>> save(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody MetaSnapshotDTO snapshot) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        int touched = snapshotCase.save(code, actingTenantId, snapshot);
        return AjaxResult.success(Map.of("touched", touched));
    }

    /** 只校验，不落库。 */
    @RequirePerm("nl2sql:meta:view")
    @PostMapping("/validate")
    public AjaxResult<MetaValidateResultDTO> validate(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody MetaSnapshotDTO snapshot) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(snapshotCase.validate(code, actingTenantId, snapshot));
    }

    /** 从物理库读结构并合并。 */
    @RequirePerm("nl2sql:dataset:edit")
    @PostMapping("/introspect")
    public AjaxResult<IIntrospectCase.MergeResult> introspect(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestParam(value = "withSamples", required = false, defaultValue = "false") boolean withSamples,
            @RequestParam(value = "schema", required = false) String schema) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(introspectCase.introspect(code, actingTenantId, withSamples, schema));
    }

    /** 确认全部列（table 参数存在时只确认该表） */
    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/columns/confirm")
    public AjaxResult<Map<String, Object>> confirmColumns(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestParam(value = "table", required = false) String table) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(Map.of(
                "confirmed", snapshotCase.confirmColumns(code, actingTenantId, table)));
    }

    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/metrics/confirm")
    public AjaxResult<Map<String, Object>> confirmMetrics(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(Map.of("confirmed", snapshotCase.confirmMetrics(code, actingTenantId)));
    }

    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/relations/confirm")
    public AjaxResult<Map<String, Object>> confirmRelations(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(Map.of("confirmed", snapshotCase.confirmRelations(code, actingTenantId)));
    }

    /** 增量改列（PATCH /meta/columns）。 */
    @RequirePerm("nl2sql:meta:edit")
    @PatchMapping("/columns")
    public AjaxResult<Map<String, Object>> patchColumns(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody Map<String, List<MetaSnapshotDTO.Column>> body) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        // 增量改 = 读出当前快照 → 按 key 覆盖那几列 → 整份保存。
        MetaSnapshotDTO current = snapshotCase.load(code, actingTenantId);
        List<MetaSnapshotDTO.Column> items = body == null ? null : body.get("items");
        int touched = 0;
        int rowsSaved = 0;
        if (items != null && !items.isEmpty()) {
            java.util.Map<String, MetaSnapshotDTO.Column> byKey = new java.util.LinkedHashMap<>();
            for (MetaSnapshotDTO.Column column : items) {
                // key = 表名 + 列名（列名的唯一性只在表内成立）
                byKey.put(column.getTableName() + "." + column.getName(), column);
            }
            for (MetaSnapshotDTO.Table table : current.getTables()) {
                List<MetaSnapshotDTO.Column> merged = new java.util.ArrayList<>();
                for (MetaSnapshotDTO.Column column : table.getColumns()) {
                    MetaSnapshotDTO.Column patch = byKey.remove(table.getName() + "." + column.getName());
                    merged.add(patch == null ? column : mergeColumn(column, patch));
                }
                table.setColumns(merged);
            }
            if (!byKey.isEmpty()) {
                // 补了不存在的列：静默忽略会让"改了没生效"无从查起 用异常而不是 AjaxResult.error：管理台的失败统一走裸 {error,hint。
                throw new vip.changpeng.nl2sql.types.exception.AppException(
                        vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                        "以下列不存在：" + String.join(", ", byKey.keySet()),
                        "表名 + 列名必须与当前语义层一致；刷新页面后重试");
            }
            rowsSaved = snapshotCase.save(code, actingTenantId, current);
            // touched 回答"这次改了几条"，不是"整份保存写了几行"。
            touched = items.size();
        }
        return AjaxResult.success(Map.of("touched", touched, "rowsSaved", rowsSaved));
    }

    /** 把补丁里传了的字段盖到原列上，没传的保持原值。 */
    private static MetaSnapshotDTO.Column mergeColumn(MetaSnapshotDTO.Column base,
                                                      MetaSnapshotDTO.Column patch) {
        if (patch.getBizName() != null) base.setBizName(patch.getBizName());
        if (patch.getDataType() != null) base.setDataType(patch.getDataType());
        if (patch.getRole() != null) base.setRole(patch.getRole());
        if (patch.getDescription() != null) base.setDescription(patch.getDescription());
        if (patch.getAliases() != null && !patch.getAliases().isEmpty()) base.setAliases(patch.getAliases());
        if (patch.getOptions() != null) base.setOptions(patch.getOptions());
        if (patch.getOrd() != null) base.setOrd(patch.getOrd());
        if (patch.getQueryable() != null) base.setQueryable(patch.getQueryable());
        if (patch.getUnit() != null) base.setUnit(patch.getUnit());
        if (patch.getNullable() != null) base.setNullable(patch.getNullable());
        if (patch.getSensitive() != null) base.setSensitive(patch.getSensitive());
        if (patch.getReviewStatus() != null) base.setReviewStatus(patch.getReviewStatus());
        if (patch.getSampleValues() != null) base.setSampleValues(patch.getSampleValues());
        return base;
    }

    /** 增量改指标。 */
    @RequirePerm("nl2sql:meta:edit")
    @PatchMapping("/metrics")
    public AjaxResult<Map<String, Object>> patchMetrics(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody Map<String, List<MetaSnapshotDTO.Metric>> body) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        MetaSnapshotDTO current = snapshotCase.load(code, actingTenantId);
        List<MetaSnapshotDTO.Metric> items = body == null ? null : body.get("items");
        int touched = 0;
        int rowsSaved = 0;
        if (items != null && !items.isEmpty()) {
            java.util.Map<String, MetaSnapshotDTO.Metric> byCode = new java.util.LinkedHashMap<>();
            for (MetaSnapshotDTO.Metric metric : items) {
                byCode.put(metric.getCode(), metric);
            }
            List<MetaSnapshotDTO.Metric> merged = new java.util.ArrayList<>();
            for (MetaSnapshotDTO.Metric metric : current.getMetrics()) {
                MetaSnapshotDTO.Metric patch = byCode.remove(metric.getCode());
                merged.add(patch == null ? metric : mergeMetric(metric, patch));
            }
            if (!byCode.isEmpty()) {
                throw new vip.changpeng.nl2sql.types.exception.AppException(
                        vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                        "以下指标不存在：" + String.join(", ", byCode.keySet()),
                        "指标编码必须与当前语义层一致；刷新页面后重试");
            }
            current.setMetrics(merged);
            rowsSaved = snapshotCase.save(code, actingTenantId, current);
            touched = items.size();
        }
        return AjaxResult.success(Map.of("touched", touched, "rowsSaved", rowsSaved));
    }

    /** 指标版的字段合并，理由同 {@link #mergeColumn}：前端只发改动字段， 整对象替换会让 expr 之类的必填列变 null，落库直接失败。 */
    private static MetaSnapshotDTO.Metric mergeMetric(MetaSnapshotDTO.Metric base,
                                                      MetaSnapshotDTO.Metric patch) {
        if (patch.getBizName() != null) base.setBizName(patch.getBizName());
        if (patch.getExpr() != null) base.setExpr(patch.getExpr());
        if (patch.getRequires() != null && !patch.getRequires().isEmpty()) base.setRequires(patch.getRequires());
        if (patch.getCaliberDesc() != null) base.setCaliberDesc(patch.getCaliberDesc());
        if (patch.getBaseFilter() != null) base.setBaseFilter(patch.getBaseFilter());
        if (patch.getUnit() != null) base.setUnit(patch.getUnit());
        if (patch.getDescription() != null) base.setDescription(patch.getDescription());
        if (patch.getAliases() != null && !patch.getAliases().isEmpty()) base.setAliases(patch.getAliases());
        if (patch.getDefaultTimeCol() != null) base.setDefaultTimeCol(patch.getDefaultTimeCol());
        if (patch.getPriority() != null) base.setPriority(patch.getPriority());
        if (patch.getReviewStatus() != null) base.setReviewStatus(patch.getReviewStatus());
        return base;
    }

    // 指标辅助（管理台补齐 收尾）

    /** 各指标的差评汇总（GET /meta/metric-feedback）。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/metric-feedback")
    public AjaxResult<List<Map<String, Object>>> metricFeedback(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(observabilityCase.metricFeedback(code, actingTenantId));
    }

    /** 语义层体检（GET /meta/todos）。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/todos")
    public AjaxResult<MetaTodoViewDTO> todos(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metaTodoCase.todos(code, actingTenantId));
    }

    /** 派生指标建议（GET /meta/metric-suggestions）。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/metric-suggestions")
    public AjaxResult<List<MetricSuggestionDTO>> metricSuggestions(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metricMiningCase.suggestions(code, actingTenantId));
    }

    /** 指标草稿（GET /meta/metric-drafts）：从问答日志聚类出来的候选指标。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/metric-drafts")
    public AjaxResult<List<MetricDraftDTO>> metricDrafts(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestParam(value = "days", required = false, defaultValue = "30") int days) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metricMiningCase.drafts(code, actingTenantId, days));
    }

    /** 挖掘诊断（GET /meta/metric-drafts/diagnosis）。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/metric-drafts/diagnosis")
    public AjaxResult<MetricDraftDiagnosisDTO> metricDraftsDiagnosis(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestParam(value = "days", required = false, defaultValue = "30") int days) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(metricMiningCase.diagnosis(code, actingTenantId, days));
    }

    /** 采纳草稿（POST /meta/metric-drafts/adopt）。 */
    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/metric-drafts/adopt")
    public AjaxResult<Map<String, Object>> adoptDrafts(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody(required = false) MetricDraftsAdoptDTO body) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        List<String> codes = body == null || body.getCodes() == null ? List.of() : body.getCodes();
        return AjaxResult.success(metricMiningCase.adoptDrafts(code, actingTenantId, codes));
    }

    /** 某个指标的口径建议（{@code GET /meta/metrics/{code}/filter-suggestions}）。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/metrics/{metricCode}/filter-suggestions")
    public AjaxResult<Map<String, Object>> filterSuggestions(
            @PathVariable("code") String code,
            @PathVariable("metricCode") String metricCode,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(observabilityCase.filterSuggestions(code, actingTenantId, metricCode));
    }

    // 业务词典（早期）

    /** 列词条。 */
    @RequirePerm("nl2sql:meta:view")
    @GetMapping("/terms")
    public AjaxResult<List<TermViewDTO>> listTerms(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(termCase.list(code, actingTenantId));
    }

    /** 新增 / 覆盖一条。 */
    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/terms")
    public AjaxResult<TermViewDTO> saveTerm(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody(required = false) TermRequestDTO body) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(termCase.save(code, actingTenantId, body));
    }

    /** 批量导入：整批校验、整批写入；ok=false 表示一行都没写 */
    @RequirePerm("nl2sql:meta:edit")
    @PostMapping("/terms/batch")
    public AjaxResult<TermBatchAckDTO> saveTermBatch(
            @PathVariable("code") String code,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @RequestBody(required = false) TermBatchRequestDTO body) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(termCase.saveBatch(code, actingTenantId, body));
    }

    @RequirePerm("nl2sql:meta:edit")
    @DeleteMapping("/terms/{id}")
    public AjaxResult<Map<String, Object>> deleteTerm(
            @PathVariable("code") String code,
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(Map.of("deleted", termCase.delete(code, actingTenantId, id)));
    }
}
