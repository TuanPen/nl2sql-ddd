package vip.changpeng.nl2sql.domain.tenant.adapter.port;

import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;

/** 租户配额：读上限、数用量、并 锁住租户行 供并发判定。 */
public interface ITenantQuotaPort {

    /** 数据源配额。 */
    QuotaCheckVO checkDatasources(long tenantId, boolean lockTenant);

    /** 数据集配额。 */
    QuotaCheckVO checkDatasets(long tenantId, boolean lockTenant);

    /** 开放应用配额。 */
    QuotaCheckVO checkOpenApps(long tenantId, boolean lockTenant);

    /** 只取开放应用配额上限并锁租户行，供"改配额后回显"与写前置校验共用。 */
    Integer lockOpenAppQuota(long tenantId);

    /** 可空：租户不存在时返回 null，调用方据此决定"不设限"还是报错 */
    Integer openAppQuotaOf(long tenantId);

    /** 三个配额的当前用量（不带上限、不加锁）。 */
    Usage usageOf(long tenantId);

    /** 三处用量的快照。 */
    @lombok.Getter
    @lombok.Builder
    class Usage {

        private final int datasources;

        private final int datasets;

        private final int apps;
    }
}
