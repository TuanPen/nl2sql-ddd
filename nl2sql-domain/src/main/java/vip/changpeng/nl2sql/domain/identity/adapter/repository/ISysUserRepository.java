package vip.changpeng.nl2sql.domain.identity.adapter.repository;

import vip.changpeng.nl2sql.domain.identity.model.entity.SysUserEntity;

import java.util.List;
import java.util.Set;

/** 用户与权限的读端口（底座 sys_* 表的只读视图）。 */
public interface ISysUserRepository {

    /** 按完整登录名取用户凭证。 */
    SysUserEntity findByUserName(String userName);

    SysUserEntity findById(Long userId);

    /** 用户的角色编码集合。 */
    Set<String> findRoleKeys(Long userId);

    /** 用户的扁平权限点集合（角色 → 菜单）。 */
    Set<String> findPermissions(Long userId);

    /** 某个租户下的全部用户 id（未删除的）。 */
    List<Long> findUserIdsOfTenant(Long tenantId);
}
