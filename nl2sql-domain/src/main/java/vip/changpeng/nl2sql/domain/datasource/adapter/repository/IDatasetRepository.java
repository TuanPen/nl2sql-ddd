package vip.changpeng.nl2sql.domain.datasource.adapter.repository;

import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;

import java.util.List;

/** 数据集仓储。 */
public interface IDatasetRepository {

    /** 按编码取数据集。 */
    DatasetEntity findByCode(String code);

    /** 管理台清单：含已停用；tenantId 为 null 时返回全部 */
    List<DatasetEntity> list(Long tenantId);

    /** 某数据源下仍可用（active）的数据集数量。 */
    int countActiveByDatasource(Long datasourceId);
}
