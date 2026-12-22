package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/** 指标保存入参（新增与更新共用）。 */
@Data
public class MetaMetricSaveDTO {

    /** 指标编码；新增必填，更新时以路径为准 */
    private String code;

    /** 中文业务名，用户就用它来提问 */
    @NotBlank(message = "指标业务名不能为空")
    private String bizName;

    /** 聚合表达式，如 SUM(amount)。 */
    private String expr;

    /** 计算前必须先加载的表 */
    private List<String> requires;

    /** 口语别名 */
    private List<String> aliases;

    /** 人话口径：可出网的那一句 */
    private String caliberDesc;

    /** 口径的 SQL 片段（如 status = 1）：进 SQL，不进 prompt 展示 */
    private String baseFilter;

    /** 单位（元/单/%） */
    private String unit;

    /** 自然语言说明，进 prompt */
    private String description;

    /** 默认时间列；为空表示该指标没有天然时间维度 */
    private String defaultTimeCol;

    /** 同义词冲突时的仲裁优先级，大者胜；为空按 0 */
    private Integer priority;

    /** 确认状态；管理台 不做流转，为空按 true */
    private Boolean reviewed;
}
