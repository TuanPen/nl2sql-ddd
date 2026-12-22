package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** datasource 的持久化对象，字段与表列一一对应。 */
@Data
public class DatasourcePO {

    private Long id;
    private String code;
    private String name;
    private String jdbcUrl;
    private String username;
    private String passwordEnc;
    private Integer keyVersion;
    private String dialect;
    private String dbProduct;
    private String dbVersion;
    private Integer poolMax;
    private Integer connTimeoutMs;
    private Integer idleTimeoutMs;
    private Integer maxLifetimeMs;
    private Integer queryTimeoutS;
    private Integer maxRows;
    private Boolean readOnly;
    private String status;
    private Long revision;

    /** 这两列是 timestamptz，必须用 OffsetDateTime。 */
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Long tenantId;
}
