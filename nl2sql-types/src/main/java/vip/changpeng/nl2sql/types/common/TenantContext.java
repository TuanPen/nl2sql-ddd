package vip.changpeng.nl2sql.types.common;

/** 租户上下文（Shared Kernel）。 */
public final class TenantContext {

    private static final ThreadLocal<Long> TENANT_ID = new ThreadLocal<>();

    private static final ThreadLocal<Long> OPERATOR_TENANT_ID = new ThreadLocal<>();

    private TenantContext() {
    }

    /** 写入当前请求的租户上下文。 */
    public static void set(Long tenantId, Long operatorTenantId) {
        TENANT_ID.set(tenantId);
        OPERATOR_TENANT_ID.set(operatorTenantId);
    }

    /** 生效租户 ID；未设置时返回 null，由调用方决定是拒绝还是回落默认租户。 */
    public static Long getTenantId() {
        return TENANT_ID.get();
    }

    /** 操作者归属租户 ID。 */
    public static Long getOperatorTenantId() {
        return OPERATOR_TENANT_ID.get();
    }

    /** 当前是否为平台视角（超管）。 */
    public static boolean isPlatformView() {
        return TenantConstants.PLATFORM_TENANT_ID.equals(getTenantId());
    }

    /** 清理上下文，必须在请求结束时调用，否则线程复用会串租户。 */
    public static void clear() {
        TENANT_ID.remove();
        OPERATOR_TENANT_ID.remove();
    }
}
