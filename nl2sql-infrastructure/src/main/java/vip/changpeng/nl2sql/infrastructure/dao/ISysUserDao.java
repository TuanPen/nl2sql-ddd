package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.SysUserPO;

import java.util.List;

/** 底座 sys_user / sys_role / sys_menu 的只读访问。 */
public interface ISysUserDao {

    /** 按完整登录名取。 */
    SysUserPO selectByUserName(@Param("userName") String userName);

    SysUserPO selectById(@Param("userId") Long userId);

    /** 角色编码（role_key），按 role_id 升序。 */
    List<String> selectRoleKeys(@Param("userId") Long userId);

    /** 扁平权限点（角色 → 菜单）。 */
    List<String> selectPermissions(@Param("userId") Long userId);

    /** 某租户下未删除的用户 id。 */
    List<Long> selectUserIdsOfTenant(@Param("tenantId") Long tenantId);
}
