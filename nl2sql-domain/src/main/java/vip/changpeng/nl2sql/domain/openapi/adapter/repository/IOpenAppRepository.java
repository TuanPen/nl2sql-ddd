package vip.changpeng.nl2sql.domain.openapi.adapter.repository;

import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;

/** 开放应用仓储（只读部分；写入在开放平台应用管理的管理台用例里补）。 */
public interface IOpenAppRepository {

    /** 按主键取。 */
    OpenAppEntity findById(long appId);

    /** 按 client_id 取（换令牌时用）。 */
    OpenAppEntity findByClientId(String clientId);

    /** 刷新最近调用时间。 */
    void touchLastUsed(long appId);

    /** 该租户名下未删除的应用数。 */
    int countByTenant(long tenantId);
}
