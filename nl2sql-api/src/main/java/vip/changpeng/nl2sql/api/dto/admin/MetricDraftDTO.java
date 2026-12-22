package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一条指标草稿（管理台）。 */
@Data
@Builder
public class MetricDraftDTO {

    private String code;

    private String bizName;

    /** 聚合表达式原文；采纳时用它写入，不需要前端回传 */
    private String expr;

    private List<String> requires;

    /** 这些查询曾按哪些列分组 */
    private List<String> groupByColumns;

    /** 原 SQL 在 WHERE 里过滤过的列。 */
    private List<String> filterColumns;

    /** 通道 B（模型直接写 SQL）的出现次数 */
    private int freeformHits;

    /** 通道 A 的不同问句数；同一问句问十次只算一次 */
    private int irDistinctQuestions;

    /** 综合分数，等于上面两个数之和；排序依据 */
    private int score;

    /** 最多三条样本问句 */
    private List<String> sampleQuestions;

    /** 口径提醒；为空表示没有需要额外说明的事 */
    private String note;

    /** HIGH / MEDIUM */
    private String confidence;

    /** 置信度的人话说明，前端可直接显示，不必自己维护一份码表 */
    private String confidenceDesc;
}
