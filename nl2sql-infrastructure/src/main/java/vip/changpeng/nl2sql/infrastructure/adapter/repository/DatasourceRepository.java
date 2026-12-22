package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasourceDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasourcePO;

import java.util.List;
import java.util.stream.Collectors;

/** 数据源仓储实现：DAO 查库，转成领域实体。 */
@Repository
public class DatasourceRepository implements IDatasourceRepository {

    @Resource
    private IDatasourceDao datasourceDao;

    @Override
    public DatasourceEntity findById(Long id) {
        if (id == null) {
            return null;
        }
        return toEntity(datasourceDao.selectById(id));
    }

    @Override
    public DatasourceEntity findByCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return toEntity(datasourceDao.selectByCode(code));
    }

    @Override
    public List<DatasourceEntity> findActive(Long tenantId) {
        return datasourceDao.selectActive(tenantId).stream()
                .map(this::toEntity)
                .collect(Collectors.toList());
    }

    @Override
    public List<DatasourceEntity> list(Long tenantId) {
        return datasourceDao.selectAll(tenantId).stream()
                .map(this::toEntity)
                .collect(Collectors.toList());
    }

    private DatasourceEntity toEntity(DatasourcePO po) {
        if (po == null) {
            return null;
        }
        return DatasourceEntity.builder()
                .id(po.getId())
                .code(po.getCode())
                .name(po.getName())
                .jdbcUrl(po.getJdbcUrl())
                .username(po.getUsername())
                .passwordEnc(po.getPasswordEnc())
                .keyVersion(po.getKeyVersion())
                .dbProduct(po.getDbProduct())
                .poolMax(positive(po.getPoolMax(), DatasourceEntity.DEFAULT_POOL_MAX))
                .connTimeoutMillis(positive(po.getConnTimeoutMs(), DatasourceEntity.DEFAULT_CONN_TIMEOUT_MILLIS))
                .idleTimeoutMillis(positive(po.getIdleTimeoutMs(), DatasourceEntity.DEFAULT_IDLE_TIMEOUT_MILLIS))
                .maxLifetimeMillis(positive(po.getMaxLifetimeMs(), DatasourceEntity.DEFAULT_MAX_LIFETIME_MILLIS))
                .queryTimeoutSeconds(positive(po.getQueryTimeoutS(), DatasourceEntity.DEFAULT_QUERY_TIMEOUT_SECONDS))
                .maxRows(positive(po.getMaxRows(), DatasourceEntity.DEFAULT_MAX_ROWS))
                // 只有明确写 false 才关只读；null 视为开启，"没配"不该等于"允许写"
                .readOnly(!Boolean.FALSE.equals(po.getReadOnly()))
                .status(DatasourceStatusEnumVO.of(po.getStatus()))
                .revision(po.getRevision())
                .tenantId(po.getTenantId())
                .build();
    }

    private int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
