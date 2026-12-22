package vip.changpeng.nl2sql.types.common;

/** 租户相关常量。 */
public final class TenantConstants {

    /** 平台视角的租户 ID（超管） */
    public static final Long PLATFORM_TENANT_ID = 0L;

    /** 平台视角的租户编码 */
    public static final String PLATFORM_TENANT_CODE = "platform";

    /** 默认租户编码，单租户部署时使用 */
    public static final String DEFAULT_TENANT_CODE = "default";

    private TenantConstants() {
    }

    /** 把"没声明生效租户"归一成平台视角。 */
    public static Long actingAs(Long actingTenantId) {
        return actingTenantId == null ? PLATFORM_TENANT_ID : actingTenantId;
    }

    /** 声明了 actingTenantId 的调用方，是否有资格操作归属 ownerTenantId 的数据。 */
    public static boolean canAct(Long ownerTenantId, Long actingTenantId) {
        Long acting = actingAs(actingTenantId);
        if (PLATFORM_TENANT_ID.equals(acting)) {
            return true;
        }
        return acting.equals(ownerTenantId);
    }
}
