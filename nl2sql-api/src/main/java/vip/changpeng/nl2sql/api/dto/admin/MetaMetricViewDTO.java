package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 指标详情（管理台列表与编辑回显）。 */
@Data
@Builder
public class MetaMetricViewDTO {

    private String code;

    private String bizName;

    /** 聚合表达式；管理台必须看到才能编辑 */
    private String expr;

    private List<String> requires;

    private List<String> aliases;

    private String caliberDesc;

    /** 口径的 SQL 片段，同样只在管理台出网 */
    private String baseFilter;

    private String unit;

    private String description;

    private String defaultTimeCol;

    private Integer priority;

    private Boolean reviewed;
}
