package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.ExampleViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.QueryLogViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.meta.IObservabilityCase;

import java.util.List;
import java.util.Map;

/** 例库与问答日志（/api/admin/examples、/api/admin/query-logs）。 */
@RestController
@RequestMapping("/api/admin")
public class ObservabilityController {

    private final IObservabilityCase caseService;

    public ObservabilityController(IObservabilityCase caseService) {
        this.caseService = caseService;
    }

    // 示例库

    /** 列示例。 */
    @RequirePerm("nl2sql:example:list")
    @GetMapping("/examples")
    public AjaxResult<List<ExampleViewDTO>> listExamples(
            @RequestParam("dataset") String dataset,
            @RequestParam(value = "kind", required = false) String kind,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(caseService.listExamples(dataset, actingTenantId, kind));
    }

    /** 新增示例。 */
    @RequirePerm("nl2sql:example:add")
    @PostMapping("/examples")
    public AjaxResult<Map<String, Object>> createExample(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        // dataset 从 body 取（前端就是这么传的），其余字段解成 DTO
        String dataset = body == null ? null : (String) body.get("dataset");
        ExampleViewDTO dto = ExampleViewDTO.builder()
                .kind((String) body.get("kind"))
                .question((String) body.get("question"))
                .metric((String) body.get("metric"))
                .tags(toStringList(body.get("tags")))
                .ir((String) body.get("ir"))
                .sqlText((String) body.get("sqlText"))
                .build();
        return AjaxResult.success(Map.of("id", caseService.createExample(dataset, actingTenantId, dto)));
    }

    /** 从问答日志推荐候选示例。 */
    @RequirePerm("nl2sql:example:list")
    @GetMapping("/examples/candidates")
    public AjaxResult<Map<String, Object>> exampleCandidates(
            @RequestParam("dataset") String dataset,
            @RequestParam(value = "limit", required = false, defaultValue = "30") String limit,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        // 收成 String 再解析：交给 Spring 转 int 时 ?limit=abc 会落兜底 500，而契约要求 400
        int parsed;
        try {
            parsed = Integer.parseInt(limit);
        } catch (NumberFormatException e) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                    "limit 必须是整数：" + limit, "例如 ?limit=30");
        }
        return AjaxResult.success(caseService.exampleCandidates(dataset, actingTenantId, parsed));
    }

    /** 采纳选中候选。 */
    @RequirePerm("nl2sql:example:adopt")
    @PostMapping("/examples/candidates/adopt")
    public AjaxResult<Map<String, Object>> adoptCandidates(
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        String dataset = body == null ? null : (String) body.get("dataset");
        List<Long> ids = toLongList(body == null ? null : body.get("queryLogIds"));
        return AjaxResult.success(caseService.adoptCandidates(dataset, actingTenantId, ids));
    }

    @RequirePerm("nl2sql:example:remove")
    @DeleteMapping("/examples/{id}")
    public AjaxResult<Map<String, Object>> deleteExample(
            @PathVariable("id") long id,
            @RequestParam("dataset") String dataset,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(Map.of("deleted", caseService.deleteExample(dataset, actingTenantId, id)));
    }

    // 问答日志

    /** 分页列日志。 */
    @RequirePerm("nl2sql:log:list")
    @GetMapping("/query-logs")
    public AjaxResult<Map<String, Object>> listLogs(
            @RequestParam("dataset") String dataset,
            @RequestParam(value = "outcome", required = false) String outcome,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(caseService.listLogs(dataset, actingTenantId, outcome, page, size));
    }

    /** 日志详情（含 SQL 与 IR）。 */
    @RequirePerm("nl2sql:log:detail")
    @GetMapping("/query-logs/{id}")
    public AjaxResult<QueryLogViewDTO> getLog(
            @PathVariable("id") long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(caseService.getLogByTenant(id, actingTenantId));
    }

    /** 顶部统计 */
    @RequirePerm("nl2sql:log:list")
    @GetMapping("/query-logs/stats")
    public AjaxResult<Map<String, Object>> logStats(
            @RequestParam("dataset") String dataset,
            @RequestParam(value = "days", required = false, defaultValue = "7") String days,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        // 非数字给 400 而不是 500：Spring 自动转 int 时会抛异常，兜底成 500
        int parsed;
        try {
            parsed = Integer.parseInt(days);
        } catch (NumberFormatException e) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                    "days 必须是整数：" + days, "例如 ?days=7");
        }
        return AjaxResult.success(caseService.logStats(dataset, actingTenantId, parsed));
    }

    private List<String> toStringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    /** JSON 数字可能是 Integer / Long / 字符串，统一收成 Long；不合法的值直接丢掉 */
    private List<Long> toLongList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Long> out = new java.util.ArrayList<>();
        for (Object one : list) {
            try {
                out.add(Long.valueOf(String.valueOf(one)));
            } catch (NumberFormatException ignored) {
                // 交给用例层按"没选中任何日志"处理，比在控制器里抛 500 更可解释
            }
        }
        return out;
    }
}
