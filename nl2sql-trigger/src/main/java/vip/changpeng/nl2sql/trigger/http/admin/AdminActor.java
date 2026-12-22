package vip.changpeng.nl2sql.trigger.http.admin;

import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;

/** 管理台"当前生效租户"的唯一来源。 */
public final class AdminActor {

    private AdminActor() {
    }

    /** 取当前生效租户。 */
    public static Long actingTenant(Long requestedTenantId) {
        LoginUserVO user = requireLogin();
        if (!user.platformView()) {
            if (requestedTenantId != null && !requestedTenantId.equals(user.getTenantId())) {
                throw new vip.changpeng.nl2sql.types.exception.AppException(
                        vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                        "无权切换到租户 " + requestedTenantId + " 的视角",
                        // 404 而不是 403：403 会确认那个租户存在
                        "只能操作自己所属租户的数据；需要跨租户请让平台超管处理");
            }
            return user.getTenantId();
        }
        // 平台视角：不带 header 就是"看全部"，带了就是"切到某个租户"
        return requestedTenantId == null ? TenantConstants.PLATFORM_TENANT_ID : requestedTenantId;
    }

    /** 只需要身份、不需要租户切换（如取自己的用量）。 */
    public static LoginUserVO requireLogin() {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            // 正常链路上过滤器已拦过。
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "未登录", "请重新登录");
        }
        return user;
    }

    /** 是否平台视角（超管且没有切到具体租户）。 */
    public static boolean isPlatformView(Long requestedTenantId) {
        LoginUserVO user = AdminContext.get();
        if (user == null || !user.platformView()) {
            return false;
        }
        return StringUtils.isBlank(String.valueOf(requestedTenantId)) || requestedTenantId == null;
    }

    /** 平台专属操作的闸门：非超管直接 403 */
    public static void requireSuperAdmin(String what) {
        LoginUserVO user = requireLogin();
        if (!user.isSuperAdmin()) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "无权访问" + what,
                    "该功能仅平台超管可用；租户管理员只能管理自己租户内的数据源、数据集与应用");
        }
    }
}
