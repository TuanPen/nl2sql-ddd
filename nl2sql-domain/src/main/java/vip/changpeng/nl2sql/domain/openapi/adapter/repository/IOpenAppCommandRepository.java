package vip.changpeng.nl2sql.domain.openapi.adapter.repository;

import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.AppChangeVO;

import java.util.List;

/** 开放应用的写侧仓储（开放平台应用管理）。 */
public interface IOpenAppCommandRepository {

    /** 新建。 */
    long insert(OpenAppEntity app);

    /** 改配置（名称、域、scope、qps、ttl、文案、备注）。 */
    int update(OpenAppEntity app);

    /** 更新密钥哈希与前缀。 */
    int updateSecret(long appId, String secretHash, String secretPrefix);

    /** 启用 / 停用。 */
    int updateStatus(long appId, String status);

    /** 软删（del_flag = '1'）。 */
    int softDelete(long appId);

    /** 管理台清单。 */
    List<OpenAppEntity> list(Long tenantId);

    /** 该租户下是否已有同名应用（未删除的）。 */
    boolean nameTaken(long tenantId, String name, long excludeAppId);

    // 变更审计

    /** 记一条变更。 */
    void log(long appId, long tenantId, String action,
             java.util.Map<String, Object> before, java.util.Map<String, Object> after,
             String operator, Long operatorTenantId);

    /** 变更记录，按时间倒序。 */
    List<AppChangeVO> changes(long appId, int limit);
}
