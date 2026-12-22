package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Builder;
import lombok.Data;

/** 开放平台反馈的回执。 */
@Data
@Builder
public class OpenApiFeedbackAckDTO {

    private Long queryLogId;

    /** 判断编码，如 WRONG_CALIBER */
    private String verdict;

    /** 判断的中文说明 */
    private String verdictInfo;

    /** 实际落库的说明（已按长度上限截断） */
    private String comment;
}
