package vip.changpeng.nl2sql.domain.identity.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.Collections;
import java.util.Set;

/** 一次登录后的身份： 用户 + 租户 + 权限点集合 。 */
@Getter
@Builder
public class LoginUserVO {

    private final Long userId;

    /** 登录名。 */
    private final String userName;

    private final String nickName;

    /** 归属租户。 */
    private final Long tenantId;

    /** 租户编码，仅用于展示与日志 */
    private final String tenantCode;

    /** 角色编码，如 admin / nl2sql_admin；多角色时取第一个用于展示 */
    private final String roleKey;

    /** 扁平权限点，如 nl2sql:app:list。 */
    private final Set<String> permissions;

    /** 是否超级管理员（admin 角色）。 */
    private final boolean superAdmin;

    /** 会话令牌（userToken）。 */
    private final String token;

    public boolean hasPermission(String perm) {
        if (superAdmin) {
            return true;
        }
        return perm != null && permissions != null && permissions.contains(perm);
    }

    /** 平台视角：租户 0。 */
    public boolean platformView() {
        return tenantId != null && tenantId == 0L;
    }

    public Set<String> permissionsOrEmpty() {
        return permissions == null ? Collections.emptySet() : permissions;
    }
}
