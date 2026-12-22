package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** example 表的持久化对象。 */
@Data
public class ExamplePO {

    private Long id;
    private String datasetId;
    private String kind;
    private String question;
    private String metric;
    private String tags;
    private String ir;
    private String sqlText;
    private String source;
    private Long sourceLogId;
    private Boolean enabled;
    private Integer ord;
    private Long revision;
    private Long tenantId;
}
