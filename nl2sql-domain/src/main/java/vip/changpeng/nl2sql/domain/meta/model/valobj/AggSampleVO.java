package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;
import lombok.Singular;

import java.util.List;

/** 一条 SQL 解析出来的聚合结构。 */
@Data
@Builder
public class AggSampleVO {

    /** 原始问句，透传自 MiningSampleVO */
    private String question;

    /** 生成通道，透传自 MiningSampleVO */
    private String channel;

    /** 聚合表达式原文（如 SUM(order.qty)），已去掉 AS 别名。 */
    @Singular
    private List<String> aggregations;

    /** 这些 SQL 按哪些列分过组。 */
    @Singular
    private List<String> groupByColumns;

    /** 查询涉及的表，取首个作为草稿的依赖表 */
    @Singular
    private List<String> tables;

    /** WHERE / HAVING 里出现过的列。 */
    @Singular
    private List<String> filterColumns;
}
