package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 数据源配置视图。 */
@Data
@Builder
public class DatasourceViewDTO {

    private String code;

    private String name;

    private String jdbcUrl;

    private String username;

    /** 密码是否已设置（只给布尔，绝不下发密文或明文）。 */
    private Boolean passwordConfigured;

    /** 当前密文用的主密钥版本；解密失败时靠它定位"哪一代密钥" */
    private Integer keyVersion;

    private String dbProduct;

    private String dbVersion;

    private Integer poolMax;

    private Integer connTimeoutMillis;

    private Integer idleTimeoutMillis;

    private Integer maxLifetimeMillis;

    private Integer queryTimeoutSeconds;

    private Integer maxRows;

    private Boolean readOnly;

    /** active / disabled */
    private String status;

    /** 配置修订号，每次写入 +1。 */
    private Long revision;

    private Long tenantId;
}
