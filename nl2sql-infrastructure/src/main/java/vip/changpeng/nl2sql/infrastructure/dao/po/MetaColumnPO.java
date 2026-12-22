package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** meta_column 的持久化对象。 */
@Data
public class MetaColumnPO {

    private Long id;
    private String datasetId;
    private String tableName;
    private String name;
    private String bizName;
    private String dataType;
    private String role;
    private String description;
    private String aliases;
    private String options;
    private Integer ord;
    private Boolean queryable;
    private String unit;
    private Boolean nullable;
    private String sampleValues;
    private Boolean reviewed;
    private Boolean sensitive;
    private Long tenantId;
}
