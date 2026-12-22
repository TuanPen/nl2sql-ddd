package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.TriagePatchDTO;
import vip.changpeng.nl2sql.api.dto.admin.TriageQueueItemDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.feedback.IFeedbackCase;

import java.util.List;

/** 待处置问答列表与处理流转。 */
@RestController
@RequestMapping("/api/admin/query-logs")
public class QueryLogTriageController {

    private final IFeedbackCase feedbackCase;

    public QueryLogTriageController(IFeedbackCase feedbackCase) {
        this.feedbackCase = feedbackCase;
    }

    /** 待办队列（GET /api/admin/query-logs/triage）。 */
    @GetMapping("/triage")
    @RequirePerm("nl2sql:log:list")
    public AjaxResult<List<TriageQueueItemDTO>> queue(
            @RequestParam(value = "dataset", required = false) String dataset,
            @RequestParam(value = "datasetCode", required = false) String datasetCode,
            @RequestParam(value = "view", required = false) String view,
            @RequestParam(value = "triage", required = false) String triageStatus,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                // 两个参数名都收：前端日志页用 ?dataset=，脚本与旧调用方用 ?datasetCode=。
        // 只留一个会让另一边的调用静默 400，而"参数名不对"是很难从现象反推的
        String code = dataset != null ? dataset : datasetCode;
        return AjaxResult.success(feedbackCase.queue(code, actingTenantId, view, triageStatus, limit));
    }

    /** 流转处理状态。 */
    @PatchMapping("/{id}/triage")
    @RequirePerm("nl2sql:log:triage")
    public AjaxResult<TriageQueueItemDTO> triage(
            @PathVariable("id") Long id,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody TriagePatchDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(feedbackCase.triage(id, actingTenantId, dto));
    }
}
