package vip.changpeng.nl2sql.cases.sys;

import java.util.List;
import java.util.Map;

/** 角色与菜单用例（旧工程 SysRoleController / SysMenuController）。 */
public interface ISysRoleMenuCase {

    // 角色

    Map<String, Object> listRoles(Map<String, String> query, Long actingTenantId);

    Map<String, Object> getRole(long roleId, Long actingTenantId);

    long createRole(Map<String, Object> body, Long actingTenantId, String operator);

    int updateRole(Map<String, Object> body, Long actingTenantId, String operator);

    int deleteRoles(List<Long> roleIds, Long actingTenantId);

    int changeRoleStatus(long roleId, String status, Long actingTenantId, String operator);

    int updateDataScope(Map<String, Object> body, Long actingTenantId, String operator);

    Map<String, Object> roleDeptTree(long roleId, Long actingTenantId);

    Map<String, Object> allocatedUsers(Map<String, String> query, Long actingTenantId);

    Map<String, Object> unallocatedUsers(Map<String, String> query, Long actingTenantId);

    int cancelAuthUser(long userId, long roleId);

    int cancelAuthUserAll(long roleId, String userIds);

    int selectAuthUsers(long roleId, String userIds);

    // 菜单

    Map<String, Object> listMenus(Map<String, String> query);

    Map<String, Object> getMenu(long menuId);

    long createMenu(Map<String, Object> body, String operator);

    int updateMenu(Map<String, Object> body, String operator);

    int deleteMenu(long menuId);

    List<Map<String, Object>> menuTreeSelect();

    Map<String, Object> roleMenuTreeSelect(long roleId);

    int updateMenuSort(String menuIds, String orderNums);

    // 路由

    /** 登录后侧栏路由（GET /getRouters）。 */
    List<Map<String, Object>> routers(long userId, boolean superAdmin);
}
