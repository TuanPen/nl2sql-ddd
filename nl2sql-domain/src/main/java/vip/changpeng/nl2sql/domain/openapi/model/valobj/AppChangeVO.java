package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

/** 一条应用变更记录（详情抽屉的「变更记录」tab）。 */
@Getter
@Builder
public class AppChangeVO {

    private final long appId;

    /** CREATE / UPDATE / STATUS / SECRET / SELFTEST / DELETE */
    private final String action;

    private final String beforeJson;

    private final String afterJson;

    /** 操作者用户名；接入登录鉴权之前没有登录态，一律为 null */
    private final String operator;

    /** 操作者所属租户（平台超管 = 0）。 */
    private final Long operatorTenantId;

    private final OffsetDateTime createdAt;
}
