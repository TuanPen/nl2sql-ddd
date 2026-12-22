package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** meta_relation 的持久化对象。 */
@Data
public class MetaRelationPO {

    private Long id;
    private String datasetId;
    private String leftTable;
    private String leftColumn;
    private String rightTable;
    private String rightColumn;
    private String relType;
    private String description;
    private Boolean reviewed;
    private Long tenantId;
}
