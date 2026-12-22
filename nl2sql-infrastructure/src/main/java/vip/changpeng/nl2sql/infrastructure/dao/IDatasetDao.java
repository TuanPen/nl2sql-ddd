package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasetPO;

import java.util.List;

/** dataset 数据访问接口。 */
public interface IDatasetDao {

    DatasetPO selectByCode(@Param("code") String code);

    /** 管理台清单：含已停用，按编码排序 */
    List<DatasetPO> selectAll(@Param("tenantId") Long tenantId);

    /** 新增。 */
    int insert(DatasetPO po);

    /** 更新（名称、所属数据源、状态），revision 自增。 */
    int update(DatasetPO po);

    /** 停用 / 启用 */
    int updateStatus(@Param("code") String code,
                     @Param("tenantId") Long tenantId,
                     @Param("status") String status);

    /** 某个数据源下还活着的数据集数量：停用数据源前用它拦一道 */
    int countActiveByDatasource(@Param("datasourceId") Long datasourceId);

    /** 该租户已占用的数据集配额数。 */
    int countByTenant(@Param("tenantId") Long tenantId);
}
