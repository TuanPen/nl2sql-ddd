package vip.changpeng.nl2sql.api.dto.admin;

/** 管理台协议的常量（header 名等）。 */
public final class AdminConstants {

    /** 生效租户声明（超管切换租户时由请求头传入）。 */
    public static final String HEADER_ACTING_TENANT = "X-Acting-Tenant";

    private AdminConstants() {
    }
}
