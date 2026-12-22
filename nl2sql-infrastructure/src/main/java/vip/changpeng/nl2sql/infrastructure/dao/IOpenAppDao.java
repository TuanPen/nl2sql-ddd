package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenAppLogPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenAppPO;

import java.util.List;

/** open_app 数据访问。 */
public interface IOpenAppDao {

    OpenAppPO selectById(@Param("id") long id);

    OpenAppPO selectByClientId(@Param("clientId") String clientId);

    /** 刷新最近调用时间。 */
    int touchLastUsed(@Param("id") long id);

    /** 该租户未删除的应用数。 */
    int countByTenant(@Param("tenantId") long tenantId);

    // 写（开放平台应用管理）

    /** 新建，回填自增主键。 */
    int insert(OpenAppPO po);

    /** 改配置。 */
    int update(OpenAppPO po);

    /** 更新密钥哈希与前缀。 */
    int updateSecret(@Param("id") long id,
                     @Param("secretHash") String secretHash,
                     @Param("secretPrefix") String secretPrefix);

    int updateStatus(@Param("id") long id, @Param("status") String status);

    /** 软删。 */
    int softDelete(@Param("id") long id);

    /** 管理台清单。 */
    List<OpenAppPO> selectList(@Param("tenantId") Long tenantId);

    /** 同名（未删除）是否已存在，excludeId 用于更新时排除自己 */
    int countByName(@Param("tenantId") long tenantId,
                    @Param("name") String name,
                    @Param("excludeId") long excludeId);

    int insertLog(OpenAppLogPO po);

    List<OpenAppLogPO> selectLogs(@Param("appId") long appId, @Param("limit") int limit);
}
