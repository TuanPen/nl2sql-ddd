package vip.changpeng.nl2sql.domain.tenant.adapter.repository;

import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;

import java.util.List;

/** 租户仓储接口。 */
public interface ITenantRepository {

    /** 按租户编码查询。 */
    TenantEntity findByCode(String tenantCode);

    /** 按主键查询。 */
    TenantEntity findById(Long tenantId);

    /** 查询全部租户，按主键升序；供平台视角的租户列表使用。 */
    List<TenantEntity> findAll();
}
