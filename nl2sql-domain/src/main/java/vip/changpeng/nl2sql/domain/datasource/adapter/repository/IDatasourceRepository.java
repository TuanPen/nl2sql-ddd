package vip.changpeng.nl2sql.domain.datasource.adapter.repository;

import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;

import java.util.List;

/** 数据源仓储。 */
public interface IDatasourceRepository {

    DatasourceEntity findById(Long id);

    DatasourceEntity findByCode(String code);

    /** 可用数据源清单；tenantId 为 null 时返回全部 */
    List<DatasourceEntity> findActive(Long tenantId);

    /** 管理台清单： 含已停用 。 */
    List<DatasourceEntity> list(Long tenantId);
}
