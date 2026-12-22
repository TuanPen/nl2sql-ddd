package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasetDao;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasourceDao;
import vip.changpeng.nl2sql.infrastructure.dao.ITenantDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.TenantPO;

/** 租户配额的实现：锁租户行 → 读上限 → 数用量。 */
@Slf4j
@Repository
public class TenantQuotaAdapter implements ITenantQuotaPort {

    private static final String WHAT_DATASOURCE = "数据源";

    private static final String WHAT_DATASET = "数据集";

    private static final String WHAT_APP = "开放应用";

    private final ITenantDao tenantDao;

    private final IDatasourceDao datasourceDao;

    private final IDatasetDao datasetDao;

    private final IOpenAppRepository openAppRepository;

    public TenantQuotaAdapter(ITenantDao tenantDao, IDatasourceDao datasourceDao,
                              IDatasetDao datasetDao, IOpenAppRepository openAppRepository) {
        this.tenantDao = tenantDao;
        this.datasourceDao = datasourceDao;
        this.datasetDao = datasetDao;
        this.openAppRepository = openAppRepository;
    }

    @Override
    public QuotaCheckVO checkDatasources(long tenantId, boolean lockTenant) {
        TenantPO tenant = load(tenantId, lockTenant);
        if (tenant == null) {
            return unregistered(tenantId, WHAT_DATASOURCE);
        }
        // 0 = 不限（见类注释）
        return decide(WHAT_DATASOURCE, tenant.getMaxDatasources(), datasourceDao.countByTenant(tenantId));
    }

    @Override
    public QuotaCheckVO checkDatasets(long tenantId, boolean lockTenant) {
        TenantPO tenant = load(tenantId, lockTenant);
        if (tenant == null) {
            return unregistered(tenantId, WHAT_DATASET);
        }
        return decide(WHAT_DATASET, tenant.getMaxDatasets(), datasetDao.countByTenant(tenantId));
    }

    @Override
    public QuotaCheckVO checkOpenApps(long tenantId, boolean lockTenant) {
        TenantPO tenant = load(tenantId, lockTenant);
        if (tenant == null) {
            return unregistered(tenantId, WHAT_APP);
        }
        Integer quota = tenant.getOpenAppQuota();
        // 与上面两个相反：0 表示一个都不能建。
        int limit = quota == null ? 5 : quota;
        return QuotaCheckVO.builder()
                .what(WHAT_APP)
                .limit(limit)
                .used(openAppRepository.countByTenant(tenantId))
                .unlimited(false)
                .build();
    }

    @Override
    public Integer lockOpenAppQuota(long tenantId) {
        TenantPO tenant = load(tenantId, true);
        return tenant == null ? null : (tenant.getOpenAppQuota() == null ? 5 : tenant.getOpenAppQuota());
    }

    @Override
    public Integer openAppQuotaOf(long tenantId) {
        TenantPO tenant = load(tenantId, false);
        return tenant == null ? null : (tenant.getOpenAppQuota() == null ? 5 : tenant.getOpenAppQuota());
    }

    @Override
    public Usage usageOf(long tenantId) {
        return Usage.builder()
                .datasources(datasourceDao.countByTenant(tenantId))
                .datasets(datasetDao.countByTenant(tenantId))
                .apps(openAppRepository.countByTenant(tenantId))
                .build();
    }

    // 内部

    /** 读租户行。 */
    private TenantPO load(long tenantId, boolean lock) {
        return lock ? tenantDao.selectForUpdate(tenantId) : tenantDao.selectById(tenantId);
    }

    /** 数据源 / 数据集的判定：0 或负数一律视为不限。 */
    private QuotaCheckVO decide(String what, Integer limit, int used) {
        if (limit == null || limit <= 0) {
            return QuotaCheckVO.builder()
                    .what(what)
                    .limit(0)
                    .used(used)
                    .unlimited(true)
                    .build();
        }
        return QuotaCheckVO.builder()
                .what(what)
                .limit(limit)
                .used(used)
                .unlimited(false)
                .build();
    }

    /** 未注册租户：放行，但必须留 warn。 */
    private QuotaCheckVO unregistered(long tenantId, String what) {
        log.warn("租户不在 sys_tenant 中，{}配额不生效（放行）: tenantId={}", what, tenantId);
        return QuotaCheckVO.builder()
                .what(what)
                .limit(0)
                .used(0)
                .unlimited(true)
                .build();
    }
}
