package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** meta_metric 的持久化对象。 */
@Data
public class MetaMetricPO {

    private Long id;
    private String datasetId;
    private String code;
    private String bizName;
    private String expr;
    private String requires;
    private String baseFilter;
    private String unit;
    private String description;
    private String aliases;
    private String defaultTimeCol;
    private String caliberDesc;
    private Integer priority;
    private Boolean reviewed;
    private Long tenantId;
}
