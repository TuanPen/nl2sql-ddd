package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** meta_table 的持久化对象。 */
@Data
public class MetaTablePO {

    private Long id;
    private String datasetId;
    private String name;
    private String bizName;
    private String description;
    private String aliases;
    private Integer ord;
    private String grain;
    private Boolean queryable;
    private Boolean sensitive;
    private Boolean reviewed;
    private Long tenantId;
}
