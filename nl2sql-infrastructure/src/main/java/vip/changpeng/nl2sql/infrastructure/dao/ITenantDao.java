package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.TenantPO;

import java.util.List;

/** sys_tenant 数据访问接口。 */
public interface ITenantDao {

    TenantPO selectById(@Param("tenantId") Long tenantId);

    TenantPO selectByCode(@Param("tenantCode") String tenantCode);

    List<TenantPO> selectAll();

    /** 加锁读租户行（FOR UPDATE），配额判定用。 */
    TenantPO selectForUpdate(@Param("tenantId") Long tenantId);

    // 写（登录鉴权）

    /** 新建，回填自增主键。 */
    int insert(TenantPO po);

    /** 改名称 / 状态 / 到期 / 三配额 / 备注。 */
    int update(TenantPO po);

    int updateStatus(@Param("tenantId") Long tenantId, @Param("status") String status);

    /** 该租户下的用户 id（停用租户时要踢掉他们的会话） */
    java.util.List<Long> selectUserIds(@Param("tenantId") Long tenantId);
}
