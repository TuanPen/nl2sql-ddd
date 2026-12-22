package vip.changpeng.nl2sql.domain.identity;

import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

/** 当前请求的登录身份（ThreadLocal）。 */
public final class AdminContext {

    private static final ThreadLocal<LoginUserVO> CURRENT = new ThreadLocal<>();

    private AdminContext() {
    }

    public static void set(LoginUserVO user) {
        CURRENT.set(user);
    }

    /** 当前登录用户；不在管理台路径上时为 null */
    public static LoginUserVO get() {
        return CURRENT.get();
    }

    /** 当前生效租户（用于数据归属判定）。 */
    public static Long tenantIdOrNull() {
        LoginUserVO user = CURRENT.get();
        return user == null ? null : user.getTenantId();
    }

    public static boolean platformView() {
        LoginUserVO user = CURRENT.get();
        return user != null && user.platformView();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
