package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** query_feedback 的持久化对象。 */
@Data
public class FeedbackPO {

    private Long id;
    private Long queryLogId;
    private String verdict;
    private String comment;
    private OffsetDateTime createdAt;
}
