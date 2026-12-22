package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.ExamplePO;

import java.util.List;

/** example 表的访问。 */
public interface IExampleDao {

    /** 按数据集 + 租户列出，kind 为空时不过滤 */
    List<ExamplePO> selectByDataset(@Param("datasetCode") String datasetCode,
                                    @Param("tenantId") Long tenantId,
                                    @Param("kind") String kind);

    int insert(ExamplePO po);

    /** 按 id 删除。 */
    int deleteById(@Param("id") Long id,
                   @Param("datasetCode") String datasetCode,
                   @Param("tenantId") Long tenantId);
}
