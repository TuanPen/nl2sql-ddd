package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;

/** 一条反馈的回显。 */
@Data
@Builder
public class FeedbackViewDTO {

    private Long queryLogId;

    /** 判断编码，如 WRONG_CALIBER */
    private String verdict;

    /** 判断的中文说明 */
    private String verdictInfo;

    private String comment;

    private OffsetDateTime createdAt;
}
