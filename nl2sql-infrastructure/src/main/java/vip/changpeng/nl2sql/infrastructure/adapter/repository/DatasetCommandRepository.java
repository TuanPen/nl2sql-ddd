package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetCommandRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasetStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasetDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasetPO;

/** 数据集写侧实现。 */
@Repository
public class DatasetCommandRepository implements IDatasetCommandRepository {

    @Resource
    private IDatasetDao datasetDao;

    @Override
    public void insert(DatasetEntity entity) {
        datasetDao.insert(toPO(entity));
    }

    @Override
    public int update(DatasetEntity entity) {
        return datasetDao.update(toPO(entity));
    }

    @Override
    public int updateStatus(String code, Long tenantId, DatasetStatusEnumVO status) {
        return datasetDao.updateStatus(code, tenantId, status.getCode());
    }

    private DatasetPO toPO(DatasetEntity entity) {
        DatasetPO po = new DatasetPO();
        po.setCode(entity.getCode());
        po.setName(entity.getName());
        po.setDatasourceId(entity.getDatasourceId());
        po.setStatus(entity.getStatus() == null ? null : entity.getStatus().getCode());
        po.setTenantId(entity.getTenantId());
        return po;
    }
}
