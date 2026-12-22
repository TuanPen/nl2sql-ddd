package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

/** 语义层质量摘要（待办页顶部卡片）。 */
@Data
@Builder
public class MetaSummaryVO {

    /** 表数 */
    private int tables;

    /** 列数（含技术字段） */
    private int columns;

    /** 业务列数（参与 prompt 与召回的那些） */
    private int businessColumns;

    /** 关系数 */
    private int relations;

    /** 指标数 */
    private int metrics;

    /** 缺口径的指标数：空口径 = 全表都算，退款单会被一起统计而结果看起来正常 */
    private int metricsWithoutFilter;

    /** 缺业务名的业务列数 */
    private int columnsMissingBizName;

    /** 枚举列缺字典数：中文取值翻译不回库里编码，筛选查不到数且不报错 */
    private int enumWithoutDict;

    /** 待确认（reviewStatus = DRAFT）的对象总数：表 + 列 + 指标 + 关系 */
    private int pendingReview;

    /** 技术字段数：默认不进 prompt，列在待办里是为了需要时能单独放出来 */
    private int notQueryable;
}
