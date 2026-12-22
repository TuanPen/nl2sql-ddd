package vip.changpeng.nl2sql.cases.sys.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.sys.ISysRoleMenuCase;
import vip.changpeng.nl2sql.cases.sys.SysSql;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 角色 / 菜单 / 路由的 JDBC 实现。 */
@Service
public class SysRoleMenuCaseImpl implements ISysRoleMenuCase {

    private static final long SUPER_ADMIN_ROLE_ID = 1L;

    private final DataSource dataSource;

    public SysRoleMenuCaseImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    // 角色

    @Override
    public Map<String, Object> listRoles(Map<String, String> query, Long actingTenantId) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE r.del_flag = '0'");
        if (tenantScoped(actingTenantId)) {
            where.append(" AND r.tenant_id = ?");
            args.add(actingTenantId);
        }
        if (notBlank(query.get("roleName"))) {
            where.append(" AND r.role_name LIKE ?");
            args.add(SysSql.like(query.get("roleName")));
        }
        if (notBlank(query.get("roleKey"))) {
            where.append(" AND r.role_key LIKE ?");
            args.add(SysSql.like(query.get("roleKey")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND r.status = ?");
            args.add(query.get("status"));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_role r" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT r.role_id AS \"roleId\", r.role_name AS \"roleName\", r.role_key AS \"roleKey\","
                            + " r.role_sort AS \"roleSort\", r.data_scope AS \"dataScope\","
                            + " r.status AS \"status\", r.tenant_id AS \"tenantId\","
                            + " to_char(r.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\","
                            + " r.remark AS \"remark\""
                            + " FROM sys_role r" + where + " ORDER BY r.role_sort, r.role_id LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询角色列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getRole(long roleId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> role = SysSql.one(c,
                    "SELECT role_id AS \"roleId\", role_name AS \"roleName\", role_key AS \"roleKey\","
                            + " role_sort AS \"roleSort\", data_scope AS \"dataScope\","
                            + " menu_check_strictly AS \"menuCheckStrictly\","
                            + " dept_check_strictly AS \"deptCheckStrictly\", status AS \"status\","
                            + " tenant_id AS \"tenantId\", remark AS \"remark\""
                            + " FROM sys_role WHERE role_id = ? AND del_flag = '0'", roleId);
            if (role == null) {
                throw notFound("角色不存在：" + roleId);
            }
            requireSameTenant(role.get("tenantId"), actingTenantId);
            return role;
        } catch (SQLException e) {
            throw failed("查询角色失败", e);
        }
    }

    @Override
    public long createRole(Map<String, Object> body, Long actingTenantId, String operator) {
        String roleName = str(body, "roleName");
        String roleKey = str(body, "roleKey");
        if (StringUtils.isBlank(roleName) || StringUtils.isBlank(roleKey)) {
            throw invalid("角色名称与权限字符都不能为空");
        }
        long tenantId = actingTenantId == null || actingTenantId <= 0
                ? longOf(body.get("tenantId"), 0L) : actingTenantId;
        Connection c = null;
        try {
            c = dataSource.getConnection();
            long dup = SysSql.count(c,
                    "SELECT count(*) FROM sys_role WHERE role_key = ? AND del_flag = '0'", roleKey);
            if (dup > 0) {
                throw conflict("权限字符已存在：" + roleKey);
            }
            long roleId = SysSql.insert(c,
                    "INSERT INTO sys_role (role_name, role_key, role_sort, data_scope,"
                            + " menu_check_strictly, dept_check_strictly, status, del_flag,"
                            + " create_by, create_time, remark, tenant_id)"
                            + " VALUES (?,?,?,?,?,?,?,'0',?,now(),?,?) RETURNING role_id",
                    roleName.trim(), roleKey.trim(), intOf(body.get("roleSort"), 0),
                    defaultStr(body, "dataScope", "1"),
                    boolInt(body.get("menuCheckStrictly")), boolInt(body.get("deptCheckStrictly")),
                    defaultStr(body, "status", "0"), operator, str(body, "remark"), tenantId);
            replaceRoleMenus(c, roleId, body.get("menuIds"));
            return roleId;
        } catch (SQLException e) {
            throw failed("新建角色失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public int updateRole(Map<String, Object> body, Long actingTenantId, String operator) {
        long roleId = longOf(body.get("roleId"), 0L);
        if (roleId <= 0) {
            throw invalid("缺少 roleId");
        }
        Connection c = null;
        try {
            c = dataSource.getConnection();
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_role WHERE role_id = ? AND del_flag = '0'",
                    roleId);
            if (current == null) {
                throw notFound("角色不存在：" + roleId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            int n = SysSql.update(c,
                    "UPDATE sys_role SET role_name = ?, role_key = ?, role_sort = ?, status = ?,"
                            + " menu_check_strictly = ?, dept_check_strictly = ?, remark = ?,"
                            + " update_by = ?, update_time = now() WHERE role_id = ?",
                    str(body, "roleName"), str(body, "roleKey"), intOf(body.get("roleSort"), 0),
                    defaultStr(body, "status", "0"), boolInt(body.get("menuCheckStrictly")),
                    boolInt(body.get("deptCheckStrictly")), str(body, "remark"), operator, roleId);
            if (body.containsKey("menuIds")) {
                replaceRoleMenus(c, roleId, body.get("menuIds"));
            }
            return n;
        } catch (SQLException e) {
            throw failed("修改角色失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public int deleteRoles(List<Long> roleIds, Long actingTenantId) {
        if (roleIds == null || roleIds.isEmpty()) {
            throw invalid("没有选中任何角色");
        }
        if (roleIds.contains(SUPER_ADMIN_ROLE_ID)) {
            throw invalid("超级管理员角色不允许删除");
        }
        try (Connection c = dataSource.getConnection()) {
            long assigned = SysSql.count(c,
                    "SELECT count(*) FROM sys_user_role WHERE role_id IN ("
                            + SysSql.placeholders(roleIds.size()) + ")", roleIds.toArray());
            if (assigned > 0) {
                throw invalid("角色已分配给用户，不能删除");
            }
            int n = SysSql.update(c, "DELETE FROM sys_role WHERE role_id IN ("
                    + SysSql.placeholders(roleIds.size()) + ")", roleIds.toArray());
            SysSql.update(c, "DELETE FROM sys_role_menu WHERE role_id IN ("
                    + SysSql.placeholders(roleIds.size()) + ")", roleIds.toArray());
            SysSql.update(c, "DELETE FROM sys_role_dept WHERE role_id IN ("
                    + SysSql.placeholders(roleIds.size()) + ")", roleIds.toArray());
            return n;
        } catch (SQLException e) {
            throw failed("删除角色失败", e);
        }
    }

    @Override
    public int changeRoleStatus(long roleId, String status, Long actingTenantId, String operator) {
        if (!"0".equals(status) && !"1".equals(status)) {
            throw invalid("状态只能是 0（正常）或 1（停用）");
        }
        if (roleId == SUPER_ADMIN_ROLE_ID && "1".equals(status)) {
            throw invalid("超级管理员角色不允许停用");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_role WHERE role_id = ?", roleId);
            if (current == null) {
                throw notFound("角色不存在：" + roleId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            return SysSql.update(c,
                    "UPDATE sys_role SET status = ?, update_by = ?, update_time = now() WHERE role_id = ?",
                    status, operator, roleId);
        } catch (SQLException e) {
            throw failed("修改角色状态失败", e);
        }
    }

    @Override
    public int updateDataScope(Map<String, Object> body, Long actingTenantId, String operator) {
        long roleId = longOf(body.get("roleId"), 0L);
        if (roleId <= 0) {
            throw invalid("缺少 roleId");
        }
        Connection c = null;
        try {
            c = dataSource.getConnection();
            int n = SysSql.update(c,
                    "UPDATE sys_role SET data_scope = ?, dept_check_strictly = ?, update_by = ?,"
                            + " update_time = now() WHERE role_id = ?",
                    defaultStr(body, "dataScope", "1"), boolInt(body.get("deptCheckStrictly")),
                    operator, roleId);
            SysSql.update(c, "DELETE FROM sys_role_dept WHERE role_id = ?", roleId);
            for (Long deptId : idList(body.get("deptIds"))) {
                SysSql.update(c, "INSERT INTO sys_role_dept (role_id, dept_id) VALUES (?,?)",
                        roleId, deptId);
            }
            return n;
        } catch (SQLException e) {
            throw failed("保存数据权限失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public Map<String, Object> roleDeptTree(long roleId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> flat = deptRows(c, actingTenantId);
            List<Map<String, Object>> checked = SysSql.rows(c,
                    "SELECT dept_id AS \"deptId\" FROM sys_role_dept WHERE role_id = ?", roleId);
            List<Long> checkedKeys = new ArrayList<>();
            for (Map<String, Object> row : checked) {
                checkedKeys.add(longOf(row.get("deptId"), 0L));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("depts", toTree(flat, "id", "parentId", "children", 0L));
            out.put("checkedKeys", checkedKeys);
            return out;
        } catch (SQLException e) {
            throw failed("查询角色数据权限失败", e);
        }
    }

    @Override
    public Map<String, Object> allocatedUsers(Map<String, String> query, Long actingTenantId) {
        return authUsers(query, actingTenantId, true);
    }

    @Override
    public Map<String, Object> unallocatedUsers(Map<String, String> query, Long actingTenantId) {
        return authUsers(query, actingTenantId, false);
    }

    @Override
    public int cancelAuthUser(long userId, long roleId) {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "DELETE FROM sys_user_role WHERE user_id = ? AND role_id = ?", userId, roleId);
        } catch (SQLException e) {
            throw failed("取消授权失败", e);
        }
    }

    @Override
    public int cancelAuthUserAll(long roleId, String userIds) {
        List<Long> ids = idList(userIds);
        if (ids.isEmpty()) {
            throw invalid("没有选中任何用户");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "DELETE FROM sys_user_role WHERE role_id = ? AND user_id IN ("
                            + SysSql.placeholders(ids.size()) + ")",
                    concat(roleId, ids));
        } catch (SQLException e) {
            throw failed("批量取消授权失败", e);
        }
    }

    @Override
    public int selectAuthUsers(long roleId, String userIds) {
        List<Long> ids = idList(userIds);
        if (ids.isEmpty()) {
            throw invalid("没有选中任何用户");
        }
        try (Connection c = dataSource.getConnection()) {
            for (Long userId : ids) {
                long exists = SysSql.count(c,
                        "SELECT count(*) FROM sys_user_role WHERE user_id = ? AND role_id = ?",
                        userId, roleId);
                if (exists == 0) {
                    SysSql.update(c,
                            "INSERT INTO sys_user_role (user_id, role_id) VALUES (?,?)", userId, roleId);
                }
            }
            return ids.size();
        } catch (SQLException e) {
            throw failed("批量授权失败", e);
        }
    }

    // 菜单

    @Override
    public Map<String, Object> listMenus(Map<String, String> query) {
        List<Object> args = new ArrayList<>();
        // MENU_COLUMNS 自带 "WHERE 1 = 1"，这里只拼 AND。
        StringBuilder where = new StringBuilder();
        if (notBlank(query.get("menuName"))) {
            where.append(" AND menu_name LIKE ?");
            args.add(SysSql.like(query.get("menuName")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        if (notBlank(query.get("visible"))) {
            where.append(" AND visible = ?");
            args.add(query.get("visible"));
        }
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> rows = SysSql.rows(c, MENU_COLUMNS + where
                    + " ORDER BY parent_id, order_num", args.toArray());
            return table(rows, rows.size());
        } catch (SQLException e) {
            throw failed("查询菜单列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getMenu(long menuId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> menu = SysSql.one(c, MENU_COLUMNS + " AND menu_id = ?", menuId);
            if (menu == null) {
                throw notFound("菜单不存在：" + menuId);
            }
            return menu;
        } catch (SQLException e) {
            throw failed("查询菜单失败", e);
        }
    }

    @Override
    public long createMenu(Map<String, Object> body, String operator) {
        String menuName = str(body, "menuName");
        if (StringUtils.isBlank(menuName)) {
            throw invalid("菜单名称不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.insert(c,
                    "INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, query,"
                            + " route_name, is_frame, is_cache, menu_type, visible, status, perms, icon,"
                            + " create_by, create_time, remark)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,now(),?) RETURNING menu_id",
                    menuName.trim(), longOf(body.get("parentId"), 0L), intOf(body.get("orderNum"), 0),
                    defaultStr(body, "path", ""), str(body, "component"), str(body, "query"),
                    str(body, "routeName"), intOf(body.get("isFrame"), 1),
                    intOf(body.get("isCache"), 0), defaultStr(body, "menuType", "C"),
                    defaultStr(body, "visible", "0"), defaultStr(body, "status", "0"),
                    str(body, "perms"), str(body, "icon"), operator, str(body, "remark"));
        } catch (SQLException e) {
            throw failed("新建菜单失败", e);
        }
    }

    @Override
    public int updateMenu(Map<String, Object> body, String operator) {
        long menuId = longOf(body.get("menuId"), 0L);
        if (menuId <= 0) {
            throw invalid("缺少 menuId");
        }
        if (longOf(body.get("parentId"), 0L) == menuId) {
            throw invalid("上级菜单不能是自己");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "UPDATE sys_menu SET menu_name = ?, parent_id = ?, order_num = ?, path = ?,"
                            + " component = ?, query = ?, route_name = ?, is_frame = ?, is_cache = ?,"
                            + " menu_type = ?, visible = ?, status = ?, perms = ?, icon = ?,"
                            + " update_by = ?, update_time = now(), remark = ? WHERE menu_id = ?",
                    str(body, "menuName"), longOf(body.get("parentId"), 0L),
                    intOf(body.get("orderNum"), 0), defaultStr(body, "path", ""),
                    str(body, "component"), str(body, "query"), str(body, "routeName"),
                    intOf(body.get("isFrame"), 1), intOf(body.get("isCache"), 0),
                    defaultStr(body, "menuType", "C"), defaultStr(body, "visible", "0"),
                    defaultStr(body, "status", "0"), str(body, "perms"), str(body, "icon"),
                    operator, str(body, "remark"), menuId);
        } catch (SQLException e) {
            throw failed("修改菜单失败", e);
        }
    }

    @Override
    public int deleteMenu(long menuId) {
        try (Connection c = dataSource.getConnection()) {
            long children = SysSql.count(c,
                    "SELECT count(*) FROM sys_menu WHERE parent_id = ?", menuId);
            if (children > 0) {
                throw invalid("该菜单下还有子菜单，不能删除");
            }
            long assigned = SysSql.count(c,
                    "SELECT count(*) FROM sys_role_menu WHERE menu_id = ?", menuId);
            if (assigned > 0) {
                throw invalid("菜单已分配给角色，不能删除");
            }
            return SysSql.update(c, "DELETE FROM sys_menu WHERE menu_id = ?", menuId);
        } catch (SQLException e) {
            throw failed("删除菜单失败", e);
        }
    }

    @Override
    public List<Map<String, Object>> menuTreeSelect() {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> flat = SysSql.rows(c,
                    "SELECT menu_id AS \"id\", parent_id AS \"parentId\", menu_name AS \"label\""
                            + " FROM sys_menu ORDER BY parent_id, order_num");
            return toTree(flat, "id", "parentId", "children", 0L);
        } catch (SQLException e) {
            throw failed("查询菜单树失败", e);
        }
    }

    @Override
    public Map<String, Object> roleMenuTreeSelect(long roleId) {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> checked = SysSql.rows(c,
                    "SELECT menu_id AS \"menuId\" FROM sys_role_menu WHERE role_id = ?", roleId);
            List<Long> checkedKeys = new ArrayList<>();
            for (Map<String, Object> row : checked) {
                checkedKeys.add(longOf(row.get("menuId"), 0L));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("menus", menuTreeSelect());
            out.put("checkedKeys", checkedKeys);
            return out;
        } catch (SQLException e) {
            throw failed("查询角色菜单失败", e);
        }
    }

    @Override
    public int updateMenuSort(String menuIds, String orderNums) {
        if (StringUtils.isBlank(menuIds) || StringUtils.isBlank(orderNums)) {
            throw invalid("没有检测到排序修改");
        }
        String[] ids = menuIds.split(",");
        String[] orders = orderNums.split(",");
        if (ids.length != orders.length) {
            throw invalid("排序参数数量不一致");
        }
        try (Connection c = dataSource.getConnection()) {
            for (int i = 0; i < ids.length; i++) {
                SysSql.update(c, "UPDATE sys_menu SET order_num = ? WHERE menu_id = ?",
                        Integer.parseInt(orders[i].trim()), Long.parseLong(ids[i].trim()));
            }
            return ids.length;
        } catch (SQLException | NumberFormatException e) {
            throw failed("保存菜单排序失败", e);
        }
    }

    // 路由

    @Override
    public List<Map<String, Object>> routers(long userId, boolean superAdmin) {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> menus = superAdmin
                    ? SysSql.rows(c, ROUTER_COLUMNS + " AND m.menu_type IN ('M','C') AND m.status = '0'"
                    + " ORDER BY m.parent_id, m.order_num")
                    : SysSql.rows(c, ROUTER_COLUMNS
                    + " AND m.menu_type IN ('M','C') AND m.status = '0'"
                    + " AND m.menu_id IN (SELECT rm.menu_id FROM sys_role_menu rm"
                    + "   JOIN sys_user_role ur ON ur.role_id = rm.role_id"
                    + "   JOIN sys_role r ON r.role_id = rm.role_id AND r.status = '0' AND r.del_flag = '0'"
                    + "   WHERE ur.user_id = ?)"
                    + " ORDER BY m.parent_id, m.order_num", userId);
            return buildRouters(menus);
        } catch (SQLException e) {
            throw failed("查询路由失败", e);
        }
    }

    private static final String ROUTER_COLUMNS =
            "SELECT m.menu_id AS \"menuId\", m.menu_name AS \"menuName\", m.parent_id AS \"parentId\","
                    + " m.order_num AS \"orderNum\", m.path AS \"path\", m.component AS \"component\","
                    + " m.route_name AS \"routeName\", m.is_frame AS \"isFrame\","
                    + " m.is_cache AS \"isCache\", m.menu_type AS \"menuType\","
                    + " m.visible AS \"visible\", m.perms AS \"perms\", m.icon AS \"icon\""
                    + " FROM sys_menu m WHERE 1 = 1";

    private static final String MENU_COLUMNS =
            "SELECT menu_id AS \"menuId\", menu_name AS \"menuName\", parent_id AS \"parentId\","
                    + " order_num AS \"orderNum\", path AS \"path\", component AS \"component\","
                    + " query AS \"query\", route_name AS \"routeName\", is_frame AS \"isFrame\","
                    + " is_cache AS \"isCache\", menu_type AS \"menuType\", visible AS \"visible\","
                    + " status AS \"status\", perms AS \"perms\", icon AS \"icon\","
                    + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\","
                    + " remark AS \"remark\" FROM sys_menu WHERE 1 = 1";

    /** 平铺菜单 → RouterVo 树。 */
    private List<Map<String, Object>> buildRouters(List<Map<String, Object>> menus) {
        Map<Long, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (Map<String, Object> menu : menus) {
            long id = longOf(menu.get("menuId"), 0L);
            long parentId = longOf(menu.get("parentId"), 0L);
            boolean top = parentId == 0L;
            boolean dir = "M".equals(String.valueOf(menu.get("menuType")));
            String path = String.valueOf(menu.get("path") == null ? "" : menu.get("path"));
            String component = menu.get("component") == null ? null : String.valueOf(menu.get("component"));

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("name", routeName(menu, path));
            node.put("path", top ? "/" + path : path);
            node.put("hidden", "1".equals(String.valueOf(menu.get("visible"))));
            if (dir) {
                node.put("component", top ? "Layout" : "ParentView");
                node.put("alwaysShow", true);
            } else {
                node.put("component", component == null || component.isBlank() ? "ParentView" : component);
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("title", menu.get("menuName"));
            meta.put("icon", menu.get("icon"));
            meta.put("noCache", "1".equals(String.valueOf(menu.get("isCache"))));
            node.put("meta", meta);
            node.put("parentId", parentId);
            nodes.put(id, node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> menu : menus) {
            long id = longOf(menu.get("menuId"), 0L);
            long parentId = longOf(menu.get("parentId"), 0L);
            Map<String, Object> node = nodes.get(id);
            Map<String, Object> parent = nodes.get(parentId);
            if (parentId == 0L || parent == null) {
                roots.add(node);
            } else {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children =
                        (List<Map<String, Object>>) parent.computeIfAbsent("children",
                                k -> new ArrayList<Map<String, Object>>());
                children.add(node);
            }
            node.remove("parentId");
        }
        // 目录必须有子路由，否则前端 filterAsyncRouter 会把它当"空壳"丢掉； 这里提前剔掉，省得把判断规则分散到两端
        roots.removeIf(r -> "Layout".equals(r.get("component"))
                && (!(r.get("children") instanceof List<?> kids) || kids.isEmpty()));
        return roots;
    }

    private String routeName(Map<String, Object> menu, String path) {
        Object configured = menu.get("routeName");
        if (configured != null && StringUtils.isNotBlank(String.valueOf(configured))) {
            return String.valueOf(configured);
        }
        String base = path.replace("/", "");
        if (base.isEmpty()) {
            base = "menu" + longOf(menu.get("menuId"), 0L);
        }
        return base.substring(0, 1).toUpperCase(Locale.ROOT) + base.substring(1);
    }

    // 内部

    private Map<String, Object> authUsers(Map<String, String> query, Long actingTenantId,
                                          boolean allocated) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        long roleId = longOf(query.get("roleId"), 0L);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE u.del_flag = '0'");
        if (tenantScoped(actingTenantId)) {
            where.append(" AND u.tenant_id = ?");
            args.add(actingTenantId);
        }
        if (notBlank(query.get("userName"))) {
            where.append(" AND u.user_name LIKE ?");
            args.add(SysSql.like(query.get("userName")));
        }
        if (notBlank(query.get("phonenumber"))) {
            where.append(" AND u.phonenumber LIKE ?");
            args.add(SysSql.like(query.get("phonenumber")));
        }
        String inRole = "SELECT user_id FROM sys_user_role WHERE role_id = ?";
        where.append(allocated ? " AND u.user_id IN (" + inRole + ")"
                : " AND u.user_id NOT IN (" + inRole + ")");
        args.add(roleId);
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_user u" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT u.user_id AS \"userId\", u.user_name AS \"userName\","
                            + " u.nick_name AS \"nickName\", u.phonenumber AS \"phonenumber\","
                            + " u.status AS \"status\","
                            + " to_char(u.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_user u" + where + " ORDER BY u.user_id LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询角色用户失败", e);
        }
    }

    private List<Map<String, Object>> deptRows(Connection c, Long actingTenantId) throws SQLException {
        return SysSql.rows(c,
                "SELECT dept_id AS \"id\", parent_id AS \"parentId\", dept_name AS \"label\""
                        + " FROM sys_dept WHERE del_flag = '0'"
                        + (tenantScoped(actingTenantId) ? " AND tenant_id = ?" : "")
                        + " ORDER BY parent_id, order_num",
                tenantScoped(actingTenantId) ? new Object[]{actingTenantId} : new Object[]{});
    }

    private void replaceRoleMenus(Connection c, long roleId, Object menuIdsRaw) {
        List<Long> ids = idList(menuIdsRaw);
        try {
            SysSql.update(c, "DELETE FROM sys_role_menu WHERE role_id = ?", roleId);
            for (Long menuId : ids) {
                SysSql.update(c, "INSERT INTO sys_role_menu (role_id, menu_id) VALUES (?,?)",
                        roleId, menuId);
            }
        } catch (SQLException e) {
            throw failed("保存角色菜单失败", e);
        }
    }

    private List<Map<String, Object>> toTree(List<Map<String, Object>> flat, String idKey,
                                             String parentKey, String childKey, long rootParent) {
        Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> row : flat) {
            byId.put(longOf(row.get(idKey), 0L), new LinkedHashMap<>(row));
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> row : flat) {
            long id = longOf(row.get(idKey), 0L);
            long parent = longOf(row.get(parentKey), rootParent);
            Map<String, Object> node = byId.get(id);
            Map<String, Object> parentNode = byId.get(parent);
            if (parent == rootParent || parentNode == null) {
                roots.add(node);
            } else {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children =
                        (List<Map<String, Object>>) parentNode.computeIfAbsent(childKey,
                                k -> new ArrayList<Map<String, Object>>());
                children.add(node);
            }
        }
        return roots;
    }

    private static Object[] concat(long head, List<Long> tail) {
        Object[] out = new Object[tail.size() + 1];
        out[0] = head;
        for (int i = 0; i < tail.size(); i++) {
            out[i + 1] = tail.get(i);
        }
        return out;
    }

    private void requireSameTenant(Object ownerTenantId, Long actingTenantId) {
        if (!tenantScoped(actingTenantId)) {
            return;
        }
        if (longOf(ownerTenantId, -1L) != actingTenantId) {
            throw notFound("对象不存在或不属于当前租户");
        }
    }

    private boolean tenantScoped(Long actingTenantId) {
        return actingTenantId != null && actingTenantId > 0;
    }

    private static boolean notBlank(String s) {
        return StringUtils.isNotBlank(s);
    }

    private static int positive(String raw, int def) {
        try {
            int v = Integer.parseInt(StringUtils.trimToEmpty(raw));
            return v > 0 ? v : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String defaultStr(Map<String, Object> body, String key, String def) {
        String v = str(body, key);
        return StringUtils.isBlank(v) ? def : v;
    }

    private static long longOf(Object v, long def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int intOf(Object v, int def) {
        return (int) longOf(v, def);
    }

    private static String boolInt(Object v) {
        if (v == null) {
            return "1";
        }
        if (v instanceof Boolean b) {
            return b ? "1" : "0";
        }
        String s = String.valueOf(v);
        return "true".equalsIgnoreCase(s) ? "1" : ("false".equalsIgnoreCase(s) ? "0" : s);
    }

    private static List<Long> idList(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof Collection<?> col) {
            for (Object one : col) {
                long v = longOf(one, 0L);
                if (v > 0) {
                    out.add(v);
                }
            }
            return out;
        }
        for (String part : String.valueOf(raw).split(",")) {
            long v = longOf(part, 0L);
            if (v > 0) {
                out.add(v);
            }
        }
        return out;
    }

    private Map<String, Object> table(List<Map<String, Object>> rows, long total) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("total", total);
        return out;
    }

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响已完成的写入
            }
        }
    }

    private static AppException invalid(String message) {
        return new AppException(MetaErrorStageEnumVO.INPUT.getCode(), message, (String) null);
    }

    private static AppException notFound(String message) {
        return new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), message, (String) null);
    }

    private static AppException conflict(String message) {
        return new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(), message, (String) null);
    }

    private static AppException failed(String message, Exception cause) {
        return new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(),
                message + "：" + cause.getMessage(), cause);
    }
}
