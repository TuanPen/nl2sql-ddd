package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** open_app_log 的持久化对象（应用变更审计）。 */
@Data
public class OpenAppLogPO {

    private Long id;
    private Long appId;

    /** CREATE / UPDATE / STATUS / SECRET / SELFTEST / DELETE */
    private String action;

    /** 变更前快照。 */
    private String beforeJson;

    private String afterJson;

    /** 接入登录鉴权之前没有登录态，一律为 null */
    private String operator;

    private Long operatorTenantId;

    private Long tenantId;

    private OffsetDateTime createdAt;
}
