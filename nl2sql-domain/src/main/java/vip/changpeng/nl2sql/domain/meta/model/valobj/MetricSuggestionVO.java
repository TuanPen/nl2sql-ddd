package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一条派生指标建议：从 列结构 推出来的比率指标。 */
@Data
@Builder
public class MetricSuggestionVO {

    /** 建议的指标编码 */
    private String code;

    /** 建议的中文业务名 */
    private String bizName;

    /** 聚合表达式，形如 SUM(t.qualified_qty) * 100.0 / NULLIF(SUM(t.report_qty), 0)。 */
    private String expr;

    /** 依赖的表 */
    private List<String> requires;

    /** 单位，比率恒为 % */
    private String unit;

    /** 人话口径；未识别的组合为占位文案，提示要人来补 */
    private String caliberDesc;

    /** 说明，含值域与 baseFilter 待确认的提示 */
    private String description;

    /** 为什么建议它——讲清依据，让人不用猜 */
    private String rationale;

    /** 分子列，前端可高亮 */
    private String numeratorColumn;

    /** 分母列，前端可高亮 */
    private String denominatorColumn;

    /** 越高越好还是越低越好；影响答案措辞，也影响人判断这是不是自己想要的 */
    private boolean higherIsBetter;

    /** 是否是"认识的"组合。 */
    private boolean recognized;
}
