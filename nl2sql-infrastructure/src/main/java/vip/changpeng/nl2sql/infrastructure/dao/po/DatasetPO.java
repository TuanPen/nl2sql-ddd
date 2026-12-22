package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** dataset 的持久化对象，字段与表列一一对应。 */
@Data
public class DatasetPO {

    private String code;
    private String name;
    private Long datasourceId;
    private String dialect;
    private String seedPackage;
    private String status;
    private Long revision;
    private Long tenantId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
