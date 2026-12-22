package vip.changpeng.nl2sql.domain.datasource.adapter.repository;

import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasetStatusEnumVO;

/** 数据集写侧仓储。 */
public interface IDatasetCommandRepository {

    void insert(DatasetEntity entity);

    /** 更新名称、所属数据源、状态。 */
    int update(DatasetEntity entity);

    int updateStatus(String code, Long tenantId, DatasetStatusEnumVO status);
}
