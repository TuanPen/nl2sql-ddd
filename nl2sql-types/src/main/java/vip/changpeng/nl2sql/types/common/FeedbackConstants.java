package vip.changpeng.nl2sql.types.common;

/** 反馈与问题队列的契约常量。 */
public final class FeedbackConstants {

    /** 反馈补充说明的长度上限（与 query_feedback.comment 的约定一致）。 */
    public static final int COMMENT_MAX_LENGTH = 1000;

    /** 问题队列默认返回条数 */
    public static final int QUEUE_DEFAULT_LIMIT = 50;

    /** 问题队列单次最多返回条数（防止一次拉全表） */
    public static final int QUEUE_MAX_LIMIT = 200;

    private FeedbackConstants() {
    }
}
