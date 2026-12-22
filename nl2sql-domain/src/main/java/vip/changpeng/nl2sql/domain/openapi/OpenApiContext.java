package vip.changpeng.nl2sql.domain.openapi;

import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;

/** 当前请求的开放平台身份（ThreadLocal）。 */
public final class OpenApiContext {

    private static final ThreadLocal<OpenApiPrincipalVO> PRINCIPAL = new ThreadLocal<>();

    private OpenApiContext() {
    }

    public static void set(OpenApiPrincipalVO principal) {
        PRINCIPAL.set(principal);
    }

    /** 当前身份；不在开放平台路径上时为 null（内部调用没有"应用"这个概念） */
    public static OpenApiPrincipalVO get() {
        return PRINCIPAL.get();
    }

    /** 当前应用 id；内部调用返回 null。 */
    public static Long appIdOrNull() {
        OpenApiPrincipalVO p = PRINCIPAL.get();
        return p == null ? null : p.getAppId();
    }

    /** 当前令牌绑定的域；内部调用返回 null。 */
    public static String datasetCodeOrNull() {
        OpenApiPrincipalVO p = PRINCIPAL.get();
        return p == null ? null : p.getDatasetCode();
    }

    public static void clear() {
        PRINCIPAL.remove();
    }
}
