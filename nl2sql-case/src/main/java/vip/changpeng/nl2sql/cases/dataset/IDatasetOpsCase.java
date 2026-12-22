package vip.changpeng.nl2sql.cases.dataset;

import vip.changpeng.nl2sql.api.dto.admin.DatasetCacheStatusDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetReindexDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetValidateDTO;

/** 数据集运维用例：自检、重建索引。 */
public interface IDatasetOpsCase {

    /** 对当前语义层跑一遍全部自检规则，只读，不改任何数据。 */
    DatasetValidateDTO validate(String datasetCode, Long actingTenantId);

    /** 重建索引：自检通过才建，且同一数据集同一时刻只允许一个重建在跑。 */
    DatasetReindexDTO reindex(String datasetCode, Long actingTenantId);

    /** 查计划缓存的现状，只读。 */
    DatasetCacheStatusDTO cacheStatus(String datasetCode, Long actingTenantId);
}
