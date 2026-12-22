package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantCommandRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.ITenantDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.TenantPO;

/** 租户写侧仓储的实现：实体 → PO 搬运，不吞异常。 */
@Repository
public class TenantCommandRepository implements ITenantCommandRepository {

    @Resource
    private ITenantDao dao;

    @Override
    public long insert(TenantEntity tenant) {
        TenantPO po = toPO(tenant);
        dao.insert(po);
        return po.getTenantId() == null ? 0L : po.getTenantId();
    }

    @Override
    public int update(TenantEntity tenant) {
        return dao.update(toPO(tenant));
    }

    @Override
    public int updateStatus(long tenantId, String status) {
        return dao.updateStatus(tenantId, status);
    }

    private TenantPO toPO(TenantEntity tenant) {
        TenantPO po = new TenantPO();
        po.setTenantId(tenant.getTenantId());
        po.setTenantCode(tenant.getTenantCode());
        po.setTenantName(tenant.getTenantName());
        po.setStatus(tenant.getStatus() == null ? null : tenant.getStatus().getCode());
        po.setExpireAt(tenant.getExpireAt());
        po.setMaxDatasources(tenant.getMaxDatasources());
        po.setMaxDatasets(tenant.getMaxDatasets());
        po.setOpenAppQuota(tenant.getOpenAppQuota());
        po.setRemark(tenant.getRemark());
        return po;
    }
}
