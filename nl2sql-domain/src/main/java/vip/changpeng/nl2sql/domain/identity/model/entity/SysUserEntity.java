package vip.changpeng.nl2sql.domain.identity.model.entity;

import lombok.Builder;
import lombok.Getter;

/** 登录用的用户凭证视图（只含鉴权需要的列）。 */
@Getter
@Builder
public class SysUserEntity {

    /** 启用（若依惯例 0 启用 / 1 停用） */
    public static final String STATUS_ENABLED = "0";

    /** 已删除（软删） */
    public static final String DEL_YES = "1";

    private final Long userId;

    /** 完整登录名（含租户前缀时是 t_admin 这种形式，见 sys_user.user_name） */
    private final String userName;

    private final String nickName;

    /** bcrypt 哈希。 */
    private final String passwordHash;

    /** 0 启用 / 1 停用 */
    private final String status;

    private final String delFlag;

    /** 归属租户。 */
    private final Long tenantId;

    /** 是否可用：启用且未删除。 */
    public boolean usable() {
        return STATUS_ENABLED.equals(status) && !DEL_YES.equals(delFlag);
    }
}
