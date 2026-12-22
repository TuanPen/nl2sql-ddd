package vip.changpeng.nl2sql.domain.feedback.model.entity;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.feedback.model.valobj.FeedbackVerdictEnumVO;

import java.time.OffsetDateTime;

/** 一条用户反馈。 */
@Getter
@Builder
public class FeedbackEntity {

    private final Long queryLogId;

    private final FeedbackVerdictEnumVO verdict;

    /** 用户补充说明；自由文本，不参与任何逻辑判断，只供人看 */
    private final String comment;

    private final OffsetDateTime createdAt;
}
