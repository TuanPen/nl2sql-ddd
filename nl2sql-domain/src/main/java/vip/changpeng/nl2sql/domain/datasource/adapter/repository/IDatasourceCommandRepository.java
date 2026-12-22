package vip.changpeng.nl2sql.domain.datasource.adapter.repository;

import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;

/** 数据源写侧仓储。 */
public interface IDatasourceCommandRepository {

    /** 新增一条数据源。 */
    Long insert(DatasourceEntity entity);

    /** 更新配置；revision 由仓储层自增。 */
    int update(DatasourceEntity entity);

    /** 停用 / 启用。 */
    int updateStatus(String code, Long tenantId, DatasourceStatusEnumVO status);
}
