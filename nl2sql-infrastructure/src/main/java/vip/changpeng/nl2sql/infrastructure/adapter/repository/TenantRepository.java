package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.ITenantDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.TenantPO;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/** 租户仓储实现：DAO 查库，转换为领域实体。 */
@Repository
public class TenantRepository implements ITenantRepository {

    @Resource
    private ITenantDao tenantDao;

    @Override
    public TenantEntity findByCode(String tenantCode) {
        return toEntity(tenantDao.selectByCode(tenantCode));
    }

    @Override
    public TenantEntity findById(Long tenantId) {
        return toEntity(tenantDao.selectById(tenantId));
    }

    @Override
    public List<TenantEntity> findAll() {
        return tenantDao.selectAll().stream()
                .map(this::toEntity)
                .collect(Collectors.toList());
    }

    private TenantEntity toEntity(TenantPO po) {
        if (po == null) {
            return null;
        }
        return TenantEntity.builder()
                .tenantId(po.getTenantId())
                .tenantCode(po.getTenantCode())
                .tenantName(po.getTenantName())
                .status(TenantStatusEnumVO.getByCode(po.getStatus()))
                .expireAt(po.getExpireAt())
                .maxDatasources(po.getMaxDatasources())
                .maxDatasets(po.getMaxDatasets())
                .openAppQuota(po.getOpenAppQuota())
                .remark(po.getRemark())
                .createTime(po.getCreateTime())
                .build();
    }
}
