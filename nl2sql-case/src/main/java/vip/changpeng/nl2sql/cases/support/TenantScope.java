package vip.changpeng.nl2sql.cases.support;

import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

/** 管理台的租户视角换算（清单范围、新建归属）。 */
public final class TenantScope {

    private TenantScope() {
    }

    /** 清单的租户范围。 */
    public static Long listScope(Long actingTenantId) {
        Long acting = TenantConstants.actingAs(actingTenantId);
        return TenantConstants.PLATFORM_TENANT_ID.equals(acting) ? null : acting;
    }

    /** 新建时确定归属租户。 */
    public static Long resolveOwner(Long actingTenantId, Long bodyTenantId, String what) {
        Long acting = TenantConstants.actingAs(actingTenantId);
        if (TenantConstants.PLATFORM_TENANT_ID.equals(acting)) {
            if (bodyTenantId == null || bodyTenantId <= 0) {
                throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                        "平台视角新建" + what + "必须指定归属租户 tenantId",
                        "tenantId 表示这条" + what + "属于谁；平台视角本身不是租户，不能当作归属");
            }
            return bodyTenantId;
        }
        if (bodyTenantId != null && !acting.equals(bodyTenantId)) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "不能替其他租户新建" + what, "请求体里的 tenantId 与生效租户不一致");
        }
        return acting;
    }
}
