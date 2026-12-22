package vip.changpeng.nl2sql.domain.datasource.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;

/** 数据源：一条业务库的连接配置 + 执行约束。 */
@Getter
@Builder
@AllArgsConstructor
public class DatasourceEntity {

    /** 执行约束的默认值， 读写两侧共用这一份 。 */
    public static final int DEFAULT_POOL_MAX = 5;

    public static final int DEFAULT_CONN_TIMEOUT_MILLIS = 3_000;

    public static final int DEFAULT_IDLE_TIMEOUT_MILLIS = 60_000;

    public static final int DEFAULT_MAX_LIFETIME_MILLIS = 900_000;

    public static final int DEFAULT_QUERY_TIMEOUT_SECONDS = 10;

    public static final int DEFAULT_MAX_ROWS = 1_000;

    private final Long id;

    private final String code;

    private final String name;

    /** JDBC 连接串，已含方言前缀与驱动参数 */
    private final String jdbcUrl;

    private final String username;

    /** 密码密文，格式 v<ver>:<iv>:<cipher> */
    private final String passwordEnc;

    /** 密文对应的密钥版本，解密失败时用于提示"哪一代密钥" */
    private final Integer keyVersion;

    /** 数据库产品名，仅用于日志与提示，不参与路由 */
    private final String dbProduct;

    private final int poolMax;

    private final int connTimeoutMillis;

    private final int idleTimeoutMillis;

    private final int maxLifetimeMillis;

    /** 单条查询超时（秒） */
    private final int queryTimeoutSeconds;

    /** 单次查询返回行数上限，超出即截断并标记 */
    private final int maxRows;

    /** 是否强制只读连接；默认 true，关掉它需要明确理由 */
    private final boolean readOnly;

    private final DatasourceStatusEnumVO status;

    /** 配置修订号，每次改配置（换密码、调池大小）都会自增。 */
    private final Long revision;

    private final Long tenantId;

    public boolean usable() {
        return status != null && status.usable();
    }

    /** 日志与提示用标签。 */
    public String label() {
        return code + (dbProduct == null || dbProduct.isBlank() ? "" : "(" + dbProduct + ")");
    }
}
