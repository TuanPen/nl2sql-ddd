package vip.changpeng.nl2sql.domain.openapi.adapter.port;

/** 租户是否可用的只读判断。 */
public interface ITenantStatePort {

    /** 注册但停用或到期 → false */
    boolean active(long tenantId);
}
