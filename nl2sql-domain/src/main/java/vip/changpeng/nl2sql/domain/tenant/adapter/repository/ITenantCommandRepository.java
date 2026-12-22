package vip.changpeng.nl2sql.domain.tenant.adapter.repository;

import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;

/** 租户的写侧仓储（登录鉴权）。 */
public interface ITenantCommandRepository {

    /** 新建，回填自增主键。 */
    long insert(TenantEntity tenant);

    /** 改名称、状态、到期时间、三个配额、备注。 */
    int update(TenantEntity tenant);

    /** 改状态。 */
    int updateStatus(long tenantId, String status);
}
