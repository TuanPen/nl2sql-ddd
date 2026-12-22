package vip.changpeng.nl2sql.domain.datasource.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasetStatusEnumVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;

/** 数据集：一个「可以问数的集合」，以及它挂在哪个数据源上。 */
@Getter
@Builder
@AllArgsConstructor
public class DatasetEntity {

    /** 数据集编码，同时是元数据与缓存 key 的命名空间 */
    private final String code;

    /** 展示名称，仅供管理台与选择器阅读 */
    private final String name;

    /** 归属租户；写路径据此判定越权，为空说明这条记录本身不完整 */
    private final Long tenantId;

    /** 归属数据源；为空说明这条记录本身就不完整，调用方按"不可用"处理 */
    private final Long datasourceId;

    private final DatasetStatusEnumVO status;

    public boolean usable() {
        return status != null && status.usable() && datasourceId != null;
    }

    /** 声明了 actingTenantId 的调用方是否有资格改这个数据集的数据。 */
    public boolean actableBy(Long actingTenantId) {
        return TenantConstants.canAct(tenantId, actingTenantId);
    }
}
