package vip.changpeng.nl2sql.trigger.http.ask;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackSubmitDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.ask.IAskAuxCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.trigger.http.admin.AdminActor;

/** 问答页的两个只读辅助端点（/api/meta、/api/history）。 */
@RestController
@RequestMapping("/api")
public class AskAuxController {

    private final IAskAuxCase auxCase;

    /** 反馈：问答面只开放"提交"，列表与处置仍在 /api/admin/feedback（需要处置权限） */
    private final vip.changpeng.nl2sql.cases.feedback.IFeedbackCase feedbackCase;

    public AskAuxController(IAskAuxCase auxCase,
                            vip.changpeng.nl2sql.cases.feedback.IFeedbackCase feedbackCase) {
        this.auxCase = auxCase;
        this.feedbackCase = feedbackCase;
    }

    /** 用户对这次答案打一个判断（POST /api/feedback）。 */
    @PostMapping("/feedback")
    public ResponseEntity<Object> feedback(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant,
            @Valid @RequestBody FeedbackSubmitDTO dto) {
        // 生效租户只来自会话；header 仅超管可用来切换视角（与 admin 侧同一处判断）
        Long actingTenantId = AdminActor.actingTenant(requestedTenant);
        return ResponseEntity.ok(AjaxResult.success(feedbackCase.submit(actingTenantId, dto)));
    }

    /** 运行档位与语义层规模；前端的「N 表 / M 指标」徽标读它 */
    @GetMapping("/meta")
    public ResponseEntity<Object> meta(@RequestParam("datasetCode") String datasetCode) {
        return ResponseEntity.ok(AjaxResult.success(auxCase.meta(datasetCode, actorTenant())));
    }

    /** 本会话最近问过的问句。 */
    @GetMapping("/history")
    public ResponseEntity<Object> history(
            @RequestParam("datasetCode") String datasetCode,
            @RequestParam(value = "limit", required = false, defaultValue = "20") String limit) {
        int parsed;
        try {
            parsed = Integer.parseInt(limit);
        } catch (NumberFormatException e) {
            return ResponseEntity.status(AskErrorStageEnumVO.INPUT.getHttpStatus())
                    .body(new java.util.LinkedHashMap<>(java.util.Map.of(
                            "error", "limit 必须是整数：" + limit,
                            "hint", "例如 ?limit=20",
                            "stage", "INPUT")));
        }
        return ResponseEntity.ok(AjaxResult.success(
                auxCase.history(datasetCode, actorTenant(), AskSession.current(), parsed)));
    }

    private Long actorTenant() {
        LoginUserVO actor = AdminContext.get();
        return actor == null ? null : actor.getTenantId();
    }

    /** 输入联想词表。 */
    @GetMapping("/lexicon")
    public ResponseEntity<Object> lexicon(
            @RequestParam(value = "dataset", required = false) String dataset) {
        return ResponseEntity.ok(AjaxResult.success(auxCase.lexicon(dataset, actorTenant())));
    }
}
