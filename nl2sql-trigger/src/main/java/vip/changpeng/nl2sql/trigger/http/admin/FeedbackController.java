package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackSubmitDTO;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackViewDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.feedback.IFeedbackCase;

import java.util.List;

/** 用户反馈接口。 */
@RestController
@RequestMapping("/api/admin/feedback")
public class FeedbackController {

    private final IFeedbackCase feedbackCase;

    public FeedbackController(IFeedbackCase feedbackCase) {
        this.feedbackCase = feedbackCase;
    }

    @PostMapping
    @RequirePerm("nl2sql:log:triage")
    public AjaxResult<FeedbackViewDTO> submit(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody FeedbackSubmitDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return AjaxResult.success(feedbackCase.submit(actingTenantId, dto));
    }

    @GetMapping
    @RequirePerm("nl2sql:log:list")
    public AjaxResult<List<FeedbackViewDTO>> list(
            @RequestParam("queryLogId") Long queryLogId,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（见 AdminActor）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
                return AjaxResult.success(feedbackCase.listByQueryLog(queryLogId, actingTenantId));
    }
}
