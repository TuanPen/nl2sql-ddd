package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一条派生指标建议（从列结构推导的比率）。 */
@Data
@Builder
public class MetricSuggestionDTO {

    private String code;

    private String bizName;

    private String expr;

    private List<String> requires;

    private String unit;

    private String caliberDesc;

    private String description;

    /** 为什么建议它：讲依据，不让人猜 */
    private String rationale;

    private String numeratorColumn;

    private String denominatorColumn;

    private boolean higherIsBetter;

    /** 是否是认识的组合；false 表示结构像比率但这个组合没见过 */
    private boolean recognized;
}
