package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasetStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasetDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasetPO;

import java.util.List;

/** 数据集仓储实现：DAO 查库，转成领域实体。 */
@Repository
public class DatasetRepository implements IDatasetRepository {

    @Resource
    private IDatasetDao datasetDao;

    @Override
    public DatasetEntity findByCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return toEntity(datasetDao.selectByCode(code));
    }

    @Override
    public List<DatasetEntity> list(Long tenantId) {
        return datasetDao.selectAll(tenantId).stream()
                .map(this::toEntity)
                .toList();
    }

    @Override
    public int countActiveByDatasource(Long datasourceId) {
        return datasourceId == null ? 0 : datasetDao.countActiveByDatasource(datasourceId);
    }

    private DatasetEntity toEntity(DatasetPO po) {
        if (po == null) {
            return null;
        }
        return DatasetEntity.builder()
                .code(po.getCode())
                .name(po.getName())
                .tenantId(po.getTenantId())
                .datasourceId(po.getDatasourceId())
                .status(DatasetStatusEnumVO.of(po.getStatus()))
                .build();
    }
}
