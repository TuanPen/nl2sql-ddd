package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一条指标草稿：从问答日志里聚类出来的聚合表达式。 */
@Data
@Builder
public class MetricDraftVO {

    /** 建议的指标编码。 */
    private String code;

    /** 建议的中文业务名；从语义层列名推不出来时退回"表名 + 聚合" */
    private String bizName;

    /** 聚合表达式原文，采纳时原样写入 meta_metric.expr */
    private String expr;

    /** 计算它需要加载的表 */
    private List<String> requires;

    /** 这些查询按哪些列分过组，给人看"它平时被怎么切" */
    private List<String> groupByColumns;

    /** 原 SQL 在 WHERE 里过滤过的列，口径要人来定 */
    private List<String> filterColumns;

    /** 通道 B 出现次数（按日志行数） */
    private int freeformHits;

    /** 通道 A 的不同问句数（同一个问句问十次只算一次） */
    private int irDistinctQuestions;

    /** 综合分数 = freeformHits + irDistinctQuestions，排序依据 */
    private int score;

    /** 最多三条样本问句，帮人判断"这是不是我要的那个指标" */
    private List<String> sampleQuestions;

    /** 口径与来源提醒；为空表示没有需要额外提醒的事 */
    private String note;

    /** 置信度：由证据类型决定，不由分数高低决定 */
    private MetricDraftConfidenceEnumVO confidence;
}
