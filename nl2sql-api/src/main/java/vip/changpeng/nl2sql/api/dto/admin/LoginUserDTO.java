package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Set;

/** 登录成功的回执 + 当前身份（/login 与 /getInfo 共用）。 */
@Data
@Builder
public class LoginUserDTO {

    /** 会话令牌。 */
    private String token;

    private Long userId;

    private String userName;

    private String nickName;

    /** 归属租户。 */
    private Long tenantId;

    private String tenantCode;

    private String roleKey;

    /** 是否超级管理员。 */
    private boolean superAdmin;

    /** 扁平权限点。 */
    private Set<String> permissions;

    /** 额外信息（RuoYi 的 getInfo 契约里有一层 roles/permissions 包装，这里扁平化） */
    private List<String> roles;
}
