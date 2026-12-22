package vip.changpeng.nl2sql.trigger.http.openapi;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackSubmitDTO;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackViewDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiFeedbackAckDTO;
import vip.changpeng.nl2sql.cases.feedback.IFeedbackCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

/** 开放平台反馈。 */
@RestController
@RequestMapping("/openapi/v1")
public class OpenApiFeedbackController {

    private final IFeedbackCase feedbackCase;

    public OpenApiFeedbackController(IFeedbackCase feedbackCase) {
        this.feedbackCase = feedbackCase;
    }

    @RequireScope(OpenApiScopeEnumVO.FEEDBACK_WRITE)
    @PostMapping("/feedback")
    public OpenApiFeedbackAckDTO feedback(@RequestBody(required = false) FeedbackSubmitDTO dto) {
        if (dto == null) {
            // 空体不能落到"缺少 queryLogId"上：那句会让人以为字段名写错了， 而实际是整个 body 没发（忘了 Content-Type 或忘了序列化）
            throw OpenApiException.invalidRequest("缺少请求体",
                    "反馈需要 {\"queryLogId\":123,\"verdict\":\"WRONG_CALIBER\",\"comment\":\"...\"}");
        }
        OpenApiPrincipalVO principal = OpenApiContext.get();
        if (principal == null) {
            throw OpenApiException.unauthorized("缺少有效的 access_token",
                    "请在 Authorization 头带上 Bearer 令牌；若已带上仍失败，请联系平台（带 X-Request-Id）");
        }
        FeedbackViewDTO view = feedbackCase.submitForApp(principal.getAppId(), dto);
        return OpenApiFeedbackAckDTO.builder()
                .queryLogId(view.getQueryLogId())
                .verdict(view.getVerdict())
                .verdictInfo(view.getVerdictInfo())
                .comment(view.getComment())
                .build();
    }
}
