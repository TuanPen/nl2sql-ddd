package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/** 一个数据集的计划缓存现状。 */
@Getter
@Builder
public class PlanCacheStatsVO {

    private final String datasetCode;

    private final long tenantId;

    /** 当前语义层指纹。 */
    private final String semanticDigest;

    /** 该数据集该租户下的全部缓存条目 */
    private final int total;

    /** 近 7 天被命中过（或刚写入）的条目 */
    private final int active7d;

    /** 近 30 天被命中过（或刚写入）的条目 */
    private final int active30d;

    /** 指纹与当前不一致的条目数，即"已经被这次保存作废、但还留在表里"的行。 */
    private final int stale;

    /** 作废条目里最近被用过的若干条（按最后使用时间倒序，最多 5 条） */
    private final List<PlanCacheQuestionVO> staleQuestions;
}
