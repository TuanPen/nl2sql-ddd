package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.DatasourcePO;

import java.util.List;

/** datasource 数据访问接口。 */
public interface IDatasourceDao {

    DatasourcePO selectById(@Param("id") Long id);

    DatasourcePO selectByCode(@Param("code") String code);

    List<DatasourcePO> selectActive(@Param("tenantId") Long tenantId);

    /** 管理台清单： 含已停用 。 */
    List<DatasourcePO> selectAll(@Param("tenantId") Long tenantId);

    /** 新增。 */
    int insert(DatasourcePO po);

    /** 更新配置，revision 自增。 */
    int update(DatasourcePO po);

    /** 停用 / 启用；同样自增 revision */
    int updateStatus(@Param("code") String code,
                     @Param("tenantId") Long tenantId,
                     @Param("status") String status);

    /** 该租户已占用的数据源配额数。 */
    int countByTenant(@Param("tenantId") Long tenantId);
}
