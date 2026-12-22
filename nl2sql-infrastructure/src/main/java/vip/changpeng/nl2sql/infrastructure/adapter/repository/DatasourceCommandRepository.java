package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceCommandRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IDatasourceDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasourcePO;

/** 数据源写侧实现：实体 → PO，交给 DAO。 */
@Repository
public class DatasourceCommandRepository implements IDatasourceCommandRepository {

    @Resource
    private IDatasourceDao datasourceDao;

    @Override
    public Long insert(DatasourceEntity entity) {
        DatasourcePO po = toPO(entity);
        datasourceDao.insert(po);
        return po.getId();
    }

    @Override
    public int update(DatasourceEntity entity) {
        return datasourceDao.update(toPO(entity));
    }

    @Override
    public int updateStatus(String code, Long tenantId, DatasourceStatusEnumVO status) {
        return datasourceDao.updateStatus(code, tenantId, status.getCode());
    }

    /** passwordEnc / keyVersion 为空时保持为 null： SQL 里的 COALESCE 会保留原密文，这是"不传 = 不改密码"的实现点。 */
    private DatasourcePO toPO(DatasourceEntity entity) {
        DatasourcePO po = new DatasourcePO();
        po.setCode(entity.getCode());
        po.setName(entity.getName());
        po.setJdbcUrl(entity.getJdbcUrl());
        po.setUsername(entity.getUsername());
        po.setPasswordEnc(entity.getPasswordEnc());
        po.setKeyVersion(entity.getKeyVersion());
        po.setDialect(dialectOf(entity.getJdbcUrl()));
        po.setPoolMax(entity.getPoolMax());
        po.setConnTimeoutMs(entity.getConnTimeoutMillis());
        po.setIdleTimeoutMs(entity.getIdleTimeoutMillis());
        po.setMaxLifetimeMs(entity.getMaxLifetimeMillis());
        po.setQueryTimeoutS(entity.getQueryTimeoutSeconds());
        po.setMaxRows(entity.getMaxRows());
        po.setReadOnly(entity.isReadOnly());
        po.setStatus(entity.getStatus() == null ? null : entity.getStatus().getCode());
        po.setTenantId(entity.getTenantId());
        return po;
    }

    /** 方言从 JDBC URL 现推， 不从入参取 。 */
    private String dialectOf(String jdbcUrl) {
        SqlDialectEnumVO dialect = SqlDialectEnumVO.fromJdbcUrl(jdbcUrl);
        return dialect == null ? null : dialect.getCode();
    }
}
