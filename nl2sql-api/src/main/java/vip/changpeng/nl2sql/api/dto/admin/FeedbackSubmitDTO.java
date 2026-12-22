package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 用户反馈入参。 */
@Data
public class FeedbackSubmitDTO {

    @NotNull(message = "缺少 queryLogId（由问答响应下发）")
    private Long queryLogId;

    /** WRONG_ANSWER / WRONG_CALIBER / TOO_SLOW / GOOD（大小写不敏感） */
    @NotBlank(message = "缺少判断类型 verdict")
    private String verdict;

    /** 补充说明，可为空；超长按 FeedbackConstants.COMMENT_MAX_LENGTH 截断 */
    private String comment;
}
