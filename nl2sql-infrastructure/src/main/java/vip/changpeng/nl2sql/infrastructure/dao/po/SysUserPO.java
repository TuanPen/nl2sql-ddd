package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** 登录用的用户凭证 PO（只含鉴权需要的列）。 */
@Data
public class SysUserPO {

    private Long userId;
    private String userName;
    private String nickName;

    /** bcrypt 哈希。 */
    private String password;

    /** 0 启用 / 1 停用 */
    private String status;

    /** 0 未删 / 1 已删 */
    private String delFlag;

    /** 归属租户。 */
    private Long tenantId;
}
