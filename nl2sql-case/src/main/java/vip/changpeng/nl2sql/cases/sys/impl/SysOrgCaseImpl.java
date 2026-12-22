package vip.changpeng.nl2sql.cases.sys.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.sys.ISysOrgCase;
import vip.changpeng.nl2sql.cases.sys.SysSql;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用户 / 组织 / 岗位 / 个人中心的 JDBC 实现。 */
@Service
public class SysOrgCaseImpl implements ISysOrgCase {

    /** 平台超管账号，任何入口都不允许删/停用，否则会把自己锁在门外 */
    private static final long PLATFORM_ADMIN_ID = 1L;

    private final DataSource dataSource;

    private final ISecretHashPort secretHashPort;

    private final ISessionPort sessionPort;

    public SysOrgCaseImpl(DataSource dataSource, ISecretHashPort secretHashPort,
                          ISessionPort sessionPort) {
        this.dataSource = dataSource;
        this.secretHashPort = secretHashPort;
        this.sessionPort = sessionPort;
    }

    // 用户

    @Override
    public Map<String, Object> listUsers(Map<String, String> query, Long actingTenantId) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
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
        if (notBlank(query.get("status"))) {
            where.append(" AND u.status = ?");
            args.add(query.get("status"));
        }
        if (notBlank(query.get("deptId"))) {
            // 若依语义：选中组织时把子组织的人也算进来（组织是树，用户挂叶子）
            where.append(" AND (u.dept_id = ? OR u.dept_id IN ("
                    + "SELECT dept_id FROM sys_dept WHERE ancestors LIKE ?))");
            args.add(Long.valueOf(query.get("deptId")));
            args.add("%," + query.get("deptId") + ",%");
        }
        appendDateRange(where, args, query, "u.create_time");

        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_user u" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT u.user_id AS \"userId\", u.dept_id AS \"deptId\", d.dept_name AS \"deptName\","
                            + " u.user_name AS \"userName\", u.nick_name AS \"nickName\","
                            + " u.email AS \"email\", u.phonenumber AS \"phonenumber\","
                            + " u.sex AS \"sex\", u.avatar AS \"avatar\", u.status AS \"status\","
                            + " u.login_ip AS \"loginIp\", u.tenant_id AS \"tenantId\","
                            + " to_char(u.login_date,'YYYY-MM-DD HH24:MI:SS') AS \"loginDate\","
                            + " to_char(u.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\","
                            + " u.remark AS \"remark\""
                            + " FROM sys_user u LEFT JOIN sys_dept d ON d.dept_id = u.dept_id"
                            + where + " ORDER BY u.user_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            for (Map<String, Object> row : rows) {
                nestDept(row);
            }
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询用户列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getUser(long userId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> user = SysSql.one(c,
                    "SELECT u.user_id AS \"userId\", u.dept_id AS \"deptId\", d.dept_name AS \"deptName\","
                            + " u.user_name AS \"userName\", u.nick_name AS \"nickName\", u.email AS \"email\","
                            + " u.phonenumber AS \"phonenumber\", u.sex AS \"sex\", u.avatar AS \"avatar\","
                            + " u.status AS \"status\", u.tenant_id AS \"tenantId\", u.remark AS \"remark\","
                            + " to_char(u.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_user u LEFT JOIN sys_dept d ON d.dept_id = u.dept_id"
                            + " WHERE u.user_id = ? AND u.del_flag = '0'", userId);
            if (user == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(user.get("tenantId"), actingTenantId);
            nestDept(user);
            user.put("roleIds", roleIdsOf(c, userId));
            user.put("postIds", postIdsOf(c, userId));
            user.put("roles", assignedRoles(c, userId));
            user.put("posts", assignedPosts(c, userId));
            return user;
        } catch (SQLException e) {
            throw failed("查询用户失败", e);
        }
    }

    @Override
    public long createUser(Map<String, Object> body, Long actingTenantId, String operator) {
        String userName = str(body, "userName");
        if (StringUtils.isBlank(userName)) {
            throw invalid("登录名不能为空");
        }
        String rawPassword = str(body, "password");
        if (StringUtils.isBlank(rawPassword)) {
            throw invalid("密码不能为空");
        }
        long tenantId = actingTenantId == null || actingTenantId <= 0
                ? longOf(body.get("tenantId"), 0L) : actingTenantId;
        Connection c = null;
        try {
            c = dataSource.getConnection();
            long exists = SysSql.count(c,
                    "SELECT count(*) FROM sys_user WHERE user_name = ? AND del_flag = '0'", userName);
            if (exists > 0) {
                throw conflict("登录名已存在：" + userName);
            }
            long userId = SysSql.insert(c,
                    "INSERT INTO sys_user (dept_id, user_name, nick_name, user_type, email, phonenumber,"
                            + " sex, avatar, password, status, del_flag, create_by, create_time,"
                            + " remark, tenant_id)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?,'0',?,now(),?,?) RETURNING user_id",
                    longOrNull(body.get("deptId")), userName.trim(), defaultStr(body, "nickName", userName),
                    "00", str(body, "email"), str(body, "phonenumber"), defaultStr(body, "sex", "0"),
                    str(body, "avatar"), secretHashPort.hash(rawPassword),
                    defaultStr(body, "status", "0"), operator, str(body, "remark"), tenantId);
            replaceUserRoles(c, userId, body.get("roleIds"));
            replaceUserPosts(c, userId, body.get("postIds"));
            return userId;
        } catch (SQLException e) {
            throw failed("新建用户失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public int updateUser(Map<String, Object> body, Long actingTenantId, String operator) {
        long userId = longOf(body.get("userId"), 0L);
        if (userId <= 0) {
            throw invalid("缺少 userId");
        }
        Connection c = null;
        try {
            c = dataSource.getConnection();
            Map<String, Object> current = SysSql.one(c,
                    "SELECT user_id AS \"userId\", tenant_id AS \"tenantId\", user_name AS \"userName\""
                            + " FROM sys_user WHERE user_id = ? AND del_flag = '0'", userId);
            if (current == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            String userName = str(body, "userName");
            if (notBlank(userName) && !userName.equals(current.get("userName"))) {
                long dup = SysSql.count(c,
                        "SELECT count(*) FROM sys_user WHERE user_name = ? AND user_id <> ? AND del_flag = '0'",
                        userName, userId);
                if (dup > 0) {
                    throw conflict("登录名已存在：" + userName);
                }
            }
            int n = SysSql.update(c,
                    "UPDATE sys_user SET dept_id = ?, user_name = COALESCE(NULLIF(?,''), user_name),"
                            + " nick_name = ?, email = ?, phonenumber = ?, sex = ?, status = ?,"
                            + " remark = ?, update_by = ?, update_time = now()"
                            + " WHERE user_id = ? AND del_flag = '0'",
                    longOrNull(body.get("deptId")), userName, str(body, "nickName"), str(body, "email"),
                    str(body, "phonenumber"), defaultStr(body, "sex", "0"),
                    defaultStr(body, "status", "0"), str(body, "remark"), operator, userId);
            if (body.containsKey("roleIds")) {
                replaceUserRoles(c, userId, body.get("roleIds"));
            }
            if (body.containsKey("postIds")) {
                replaceUserPosts(c, userId, body.get("postIds"));
            }
            return n;
        } catch (SQLException e) {
            throw failed("修改用户失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public int deleteUsers(List<Long> userIds, Long actingTenantId) {
        if (userIds == null || userIds.isEmpty()) {
            throw invalid("没有选中任何用户");
        }
        if (userIds.contains(PLATFORM_ADMIN_ID)) {
            throw invalid("平台超管账号不允许删除");
        }
        try (Connection c = dataSource.getConnection()) {
            List<Object> args = new ArrayList<>(userIds);
            // 租户视角下把租户条件写进 SQL 本身，而不是先查一遍再删： 先查后删在并发下会留下"查的时候是 A 租户、删的时候已被改到 B"的窗口
            String tenantClause = "";
            if (tenantScoped(actingTenantId)) {
                tenantClause = " AND tenant_id = ?";
                args.add(actingTenantId);
            }
            int n = SysSql.update(c,
                    "UPDATE sys_user SET del_flag = '2', update_time = now()"
                            + " WHERE user_id IN (" + SysSql.placeholders(userIds.size()) + ")"
                            + tenantClause,
                    args.toArray());
            // 中间两张关联表不能复用 args：它此刻比 userIds 多一个 tenantId （租户视角下为 tenantClause 追加的），而这两条 SQL 没有那个 ?。
            Object[] idArgs = userIds.toArray();
            SysSql.update(c, "DELETE FROM sys_user_role WHERE user_id IN ("
                    + SysSql.placeholders(userIds.size()) + ")", idArgs);
            SysSql.update(c, "DELETE FROM sys_user_post WHERE user_id IN ("
                    + SysSql.placeholders(userIds.size()) + ")", idArgs);
            for (Long id : userIds) {
                sessionPort.removeAllOf(id);
            }
            return n;
        } catch (SQLException e) {
            throw failed("删除用户失败", e);
        }
    }

    @Override
    public int resetPassword(long userId, String rawPassword, Long actingTenantId, String operator) {
        if (StringUtils.isBlank(rawPassword)) {
            throw invalid("新密码不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_user WHERE user_id = ? AND del_flag = '0'",
                    userId);
            if (current == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            int n = SysSql.update(c,
                    "UPDATE sys_user SET password = ?, pwd_update_date = now(), update_by = ?,"
                            + " update_time = now() WHERE user_id = ?",
                    secretHashPort.hash(rawPassword), operator, userId);
            // 改密即踢下线：旧密码泄漏时，"改完还能用旧会话"等于没改
            sessionPort.removeAllOf(userId);
            return n;
        } catch (SQLException e) {
            throw failed("重置密码失败", e);
        }
    }

    @Override
    public int changeUserStatus(long userId, String status, Long actingTenantId, String operator) {
        if (!"0".equals(status) && !"1".equals(status)) {
            throw invalid("状态只能是 0（正常）或 1（停用）");
        }
        if (userId == PLATFORM_ADMIN_ID && "1".equals(status)) {
            throw invalid("平台超管账号不允许停用");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_user WHERE user_id = ? AND del_flag = '0'",
                    userId);
            if (current == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            int n = SysSql.update(c,
                    "UPDATE sys_user SET status = ?, update_by = ?, update_time = now() WHERE user_id = ?",
                    status, operator, userId);
            if ("1".equals(status)) {
                sessionPort.removeAllOf(userId);
            }
            return n;
        } catch (SQLException e) {
            throw failed("修改用户状态失败", e);
        }
    }

    @Override
    public Map<String, Object> authRole(long userId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> user = SysSql.one(c,
                    "SELECT user_id AS \"userId\", user_name AS \"userName\", tenant_id AS \"tenantId\""
                            + " FROM sys_user WHERE user_id = ? AND del_flag = '0'", userId);
            if (user == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(user.get("tenantId"), actingTenantId);
            List<Long> assigned = roleIdList(c, userId);
            List<Map<String, Object>> roles = SysSql.rows(c,
                    "SELECT role_id AS \"roleId\", role_name AS \"roleName\", role_key AS \"roleKey\""
                            + " FROM sys_role WHERE del_flag = '0'"
                            + (tenantScoped(actingTenantId) ? " AND tenant_id = ?" : "")
                            + " ORDER BY role_sort",
                    tenantScoped(actingTenantId) ? new Object[]{actingTenantId} : new Object[]{});
            for (Map<String, Object> role : roles) {
                role.put("flag", assigned.contains(longOf(role.get("roleId"), 0L)));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("user", user);
            out.put("roles", roles);
            return out;
        } catch (SQLException e) {
            throw failed("查询用户角色失败", e);
        }
    }

    @Override
    public int updateAuthRole(long userId, Object roleIds, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_user WHERE user_id = ? AND del_flag = '0'",
                    userId);
            if (current == null) {
                throw notFound("用户不存在：" + userId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            return replaceUserRoles(c, userId, roleIds);
        } catch (SQLException e) {
            throw failed("分配角色失败", e);
        }
    }

    @Override
    public List<Map<String, Object>> deptTree(Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> flat = SysSql.rows(c,
                    "SELECT dept_id AS \"id\", parent_id AS \"parentId\", dept_name AS \"label\","
                            + " status AS \"status\" FROM sys_dept WHERE del_flag = '0'"
                            + (tenantScoped(actingTenantId) ? " AND tenant_id = ?" : "")
                            + " ORDER BY parent_id, order_num",
                    tenantScoped(actingTenantId) ? new Object[]{actingTenantId} : new Object[]{});
            return toTree(flat, "id", "parentId", "children", 0L);
        } catch (SQLException e) {
            throw failed("查询组织树失败", e);
        }
    }

    // 组织

    @Override
    public Map<String, Object> listDepts(Map<String, String> query, Long actingTenantId) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE d.del_flag = '0'");
        if (tenantScoped(actingTenantId)) {
            where.append(" AND d.tenant_id = ?");
            args.add(actingTenantId);
        }
        if (notBlank(query.get("deptName"))) {
            where.append(" AND d.dept_name LIKE ?");
            args.add(SysSql.like(query.get("deptName")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND d.status = ?");
            args.add(query.get("status"));
        }
        String excludeId = query.get("excludeId");
        if (notBlank(excludeId)) {
            where.append(" AND d.dept_id <> ? AND d.ancestors NOT LIKE ?");
            args.add(Long.valueOf(excludeId));
            args.add("%," + excludeId + ",%");
        }
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT d.dept_id AS \"deptId\", d.parent_id AS \"parentId\", d.ancestors AS \"ancestors\","
                            + " d.dept_name AS \"deptName\", d.order_num AS \"orderNum\", d.leader AS \"leader\","
                            + " d.phone AS \"phone\", d.email AS \"email\", d.status AS \"status\","
                            + " d.tenant_id AS \"tenantId\","
                            + " to_char(d.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_dept d" + where + " ORDER BY d.parent_id, d.order_num",
                    args.toArray());
            return table(rows, rows.size());
        } catch (SQLException e) {
            throw failed("查询组织列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getDept(long deptId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> dept = SysSql.one(c,
                    "SELECT dept_id AS \"deptId\", parent_id AS \"parentId\", ancestors AS \"ancestors\","
                            + " dept_name AS \"deptName\", order_num AS \"orderNum\", leader AS \"leader\","
                            + " phone AS \"phone\", email AS \"email\", status AS \"status\","
                            + " tenant_id AS \"tenantId\""
                            + " FROM sys_dept WHERE dept_id = ? AND del_flag = '0'", deptId);
            if (dept == null) {
                throw notFound("组织不存在：" + deptId);
            }
            requireSameTenant(dept.get("tenantId"), actingTenantId);
            return dept;
        } catch (SQLException e) {
            throw failed("查询组织失败", e);
        }
    }

    @Override
    public long createDept(Map<String, Object> body, Long actingTenantId, String operator) {
        String deptName = str(body, "deptName");
        if (StringUtils.isBlank(deptName)) {
            throw invalid("组织名称不能为空");
        }
        long parentId = longOf(body.get("parentId"), 0L);
        long tenantId = actingTenantId == null || actingTenantId <= 0
                ? longOf(body.get("tenantId"), 0L) : actingTenantId;
        try (Connection c = dataSource.getConnection()) {
            String ancestors = ancestorsOf(c, parentId);
            long dup = SysSql.count(c,
                    "SELECT count(*) FROM sys_dept WHERE dept_name = ? AND parent_id = ? AND del_flag = '0'",
                    deptName, parentId);
            if (dup > 0) {
                throw conflict("同一上级下已存在组织：" + deptName);
            }
            return SysSql.insert(c,
                    "INSERT INTO sys_dept (parent_id, ancestors, dept_name, order_num, leader, phone,"
                            + " email, status, del_flag, create_by, create_time, tenant_id)"
                            + " VALUES (?,?,?,?,?,?,?,?,'0',?,now(),?) RETURNING dept_id",
                    parentId, ancestors, deptName.trim(), intOf(body.get("orderNum"), 0),
                    str(body, "leader"), str(body, "phone"), str(body, "email"),
                    defaultStr(body, "status", "0"), operator, tenantId);
        } catch (SQLException e) {
            throw failed("新建组织失败", e);
        }
    }

    @Override
    public int updateDept(Map<String, Object> body, Long actingTenantId, String operator) {
        long deptId = longOf(body.get("deptId"), 0L);
        if (deptId <= 0) {
            throw invalid("缺少 deptId");
        }
        long parentId = longOf(body.get("parentId"), 0L);
        if (parentId == deptId) {
            throw invalid("上级组织不能是自己");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\", ancestors AS \"ancestors\" FROM sys_dept"
                            + " WHERE dept_id = ? AND del_flag = '0'", deptId);
            if (current == null) {
                throw notFound("组织不存在：" + deptId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            if (StringUtils.isNotBlank(String.valueOf(current.get("ancestors")))
                    && String.valueOf(current.get("ancestors")).contains("," + parentId + ",")) {
                throw invalid("上级组织不能是自己的下级");
            }
            String ancestors = ancestorsOf(c, parentId);
            return SysSql.update(c,
                    "UPDATE sys_dept SET parent_id = ?, ancestors = ?, dept_name = ?, order_num = ?,"
                            + " leader = ?, phone = ?, email = ?, status = ?, update_by = ?,"
                            + " update_time = now() WHERE dept_id = ?",
                    parentId, ancestors, str(body, "deptName"), intOf(body.get("orderNum"), 0),
                    str(body, "leader"), str(body, "phone"), str(body, "email"),
                    defaultStr(body, "status", "0"), operator, deptId);
        } catch (SQLException e) {
            throw failed("修改组织失败", e);
        }
    }

    @Override
    public int deleteDept(long deptId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_dept WHERE dept_id = ? AND del_flag = '0'",
                    deptId);
            if (current == null) {
                throw notFound("组织不存在：" + deptId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            long children = SysSql.count(c,
                    "SELECT count(*) FROM sys_dept WHERE parent_id = ? AND del_flag = '0'", deptId);
            if (children > 0) {
                throw invalid("该组织下还有子组织，不能删除");
            }
            long users = SysSql.count(c,
                    "SELECT count(*) FROM sys_user WHERE dept_id = ? AND del_flag = '0'", deptId);
            if (users > 0) {
                throw invalid("该组织下还有用户，不能删除");
            }
            return SysSql.update(c,
                    "UPDATE sys_dept SET del_flag = '2', update_time = now() WHERE dept_id = ?", deptId);
        } catch (SQLException e) {
            throw failed("删除组织失败", e);
        }
    }

    @Override
    public int updateDeptSort(String deptIds, String orderNums) {
        return batchSort("sys_dept", "dept_id", deptIds, orderNums);
    }

    // 岗位

    @Override
    public Map<String, Object> listPosts(Map<String, String> query, Long actingTenantId) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (tenantScoped(actingTenantId)) {
            where.append(" AND tenant_id = ?");
            args.add(actingTenantId);
        }
        if (notBlank(query.get("postCode"))) {
            where.append(" AND post_code LIKE ?");
            args.add(SysSql.like(query.get("postCode")));
        }
        if (notBlank(query.get("postName"))) {
            where.append(" AND post_name LIKE ?");
            args.add(SysSql.like(query.get("postName")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_post" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT post_id AS \"postId\", post_code AS \"postCode\", post_name AS \"postName\","
                            + " post_sort AS \"postSort\", status AS \"status\", remark AS \"remark\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_post" + where + " ORDER BY post_sort, post_id LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询岗位列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getPost(long postId, Long actingTenantId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> post = SysSql.one(c,
                    "SELECT post_id AS \"postId\", post_code AS \"postCode\", post_name AS \"postName\","
                            + " post_sort AS \"postSort\", status AS \"status\", remark AS \"remark\","
                            + " tenant_id AS \"tenantId\" FROM sys_post WHERE post_id = ?", postId);
            if (post == null) {
                throw notFound("岗位不存在：" + postId);
            }
            requireSameTenant(post.get("tenantId"), actingTenantId);
            return post;
        } catch (SQLException e) {
            throw failed("查询岗位失败", e);
        }
    }

    @Override
    public long createPost(Map<String, Object> body, Long actingTenantId, String operator) {
        String code = str(body, "postCode");
        String name = str(body, "postName");
        if (StringUtils.isBlank(code) || StringUtils.isBlank(name)) {
            throw invalid("岗位编码与名称都不能为空");
        }
        long tenantId = actingTenantId == null || actingTenantId <= 0
                ? longOf(body.get("tenantId"), 0L) : actingTenantId;
        try (Connection c = dataSource.getConnection()) {
            long dup = SysSql.count(c, "SELECT count(*) FROM sys_post WHERE post_code = ?", code);
            if (dup > 0) {
                throw conflict("岗位编码已存在：" + code);
            }
            return SysSql.insert(c,
                    "INSERT INTO sys_post (post_code, post_name, post_sort, status, create_by,"
                            + " create_time, remark, tenant_id)"
                            + " VALUES (?,?,?,?,?,now(),?,?) RETURNING post_id",
                    code.trim(), name.trim(), intOf(body.get("postSort"), 0),
                    defaultStr(body, "status", "0"), operator, str(body, "remark"), tenantId);
        } catch (SQLException e) {
            throw failed("新建岗位失败", e);
        }
    }

    @Override
    public int updatePost(Map<String, Object> body, Long actingTenantId, String operator) {
        long postId = longOf(body.get("postId"), 0L);
        if (postId <= 0) {
            throw invalid("缺少 postId");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> current = SysSql.one(c,
                    "SELECT tenant_id AS \"tenantId\" FROM sys_post WHERE post_id = ?", postId);
            if (current == null) {
                throw notFound("岗位不存在：" + postId);
            }
            requireSameTenant(current.get("tenantId"), actingTenantId);
            return SysSql.update(c,
                    "UPDATE sys_post SET post_code = ?, post_name = ?, post_sort = ?, status = ?,"
                            + " remark = ?, update_by = ?, update_time = now() WHERE post_id = ?",
                    str(body, "postCode"), str(body, "postName"), intOf(body.get("postSort"), 0),
                    defaultStr(body, "status", "0"), str(body, "remark"), operator, postId);
        } catch (SQLException e) {
            throw failed("修改岗位失败", e);
        }
    }

    @Override
    public int deletePosts(List<Long> postIds, Long actingTenantId) {
        if (postIds == null || postIds.isEmpty()) {
            throw invalid("没有选中任何岗位");
        }
        try (Connection c = dataSource.getConnection()) {
            int n = SysSql.update(c, "DELETE FROM sys_post WHERE post_id IN ("
                    + SysSql.placeholders(postIds.size()) + ")", postIds.toArray());
            SysSql.update(c, "DELETE FROM sys_user_post WHERE post_id IN ("
                    + SysSql.placeholders(postIds.size()) + ")", postIds.toArray());
            return n;
        } catch (SQLException e) {
            throw failed("删除岗位失败", e);
        }
    }

    // 个人中心

    @Override
    public Map<String, Object> getProfile(long userId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> user = SysSql.one(c,
                    "SELECT u.user_id AS \"userId\", u.dept_id AS \"deptId\", d.dept_name AS \"deptName\","
                            + " u.user_name AS \"userName\", u.nick_name AS \"nickName\", u.email AS \"email\","
                            + " u.phonenumber AS \"phonenumber\", u.sex AS \"sex\", u.avatar AS \"avatar\","
                            + " to_char(u.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_user u LEFT JOIN sys_dept d ON d.dept_id = u.dept_id"
                            + " WHERE u.user_id = ?", userId);
            if (user == null) {
                throw notFound("用户不存在：" + userId);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("data", user);
            out.put("roleGroup", joinedNames(c,
                    "SELECT r.role_name FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id"
                            + " WHERE ur.user_id = ?", userId));
            out.put("postGroup", joinedNames(c,
                    "SELECT p.post_name FROM sys_user_post up JOIN sys_post p ON p.post_id = up.post_id"
                            + " WHERE up.user_id = ?", userId));
            return out;
        } catch (SQLException e) {
            throw failed("查询个人资料失败", e);
        }
    }

    @Override
    public int updateProfile(Map<String, Object> body, long userId, String operator) {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "UPDATE sys_user SET nick_name = ?, email = ?, phonenumber = ?, sex = ?,"
                            + " update_by = ?, update_time = now() WHERE user_id = ?",
                    str(body, "nickName"), str(body, "email"), str(body, "phonenumber"),
                    defaultStr(body, "sex", "0"), operator, userId);
        } catch (SQLException e) {
            throw failed("修改个人资料失败", e);
        }
    }

    @Override
    public int updateOwnPassword(long userId, String oldPassword, String newPassword, String operator) {
        if (StringUtils.isBlank(oldPassword) || StringUtils.isBlank(newPassword)) {
            throw invalid("旧密码与新密码都不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT password AS \"password\" FROM sys_user WHERE user_id = ? AND del_flag = '0'",
                    userId);
            if (row == null) {
                throw notFound("用户不存在：" + userId);
            }
            if (!secretHashPort.matches(oldPassword, String.valueOf(row.get("password")))) {
                throw invalid("旧密码不正确");
            }
            int n = SysSql.update(c,
                    "UPDATE sys_user SET password = ?, pwd_update_date = now(), update_by = ?,"
                            + " update_time = now() WHERE user_id = ?",
                    secretHashPort.hash(newPassword), operator, userId);
            sessionPort.removeAllOf(userId);
            return n;
        } catch (SQLException e) {
            throw failed("修改密码失败", e);
        }
    }

    @Override
    public boolean verifyPassword(long userId, String rawPassword) {
        if (StringUtils.isBlank(rawPassword)) {
            return false;
        }
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT password AS \"password\" FROM sys_user"
                            + " WHERE user_id = ? AND del_flag = '0' AND status = '0'", userId);
            return row != null
                    && secretHashPort.matches(rawPassword, String.valueOf(row.get("password")));
        } catch (SQLException e) {
            throw failed("校验密码失败", e);
        }
    }

    // 内部

    private Map<String, Object> table(List<Map<String, Object>> rows, long total) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("total", total);
        return out;
    }

    private void nestDept(Map<String, Object> row) {
        Object deptId = row.remove("deptId");
        Object deptName = row.remove("deptName");
        if (deptId != null) {
            Map<String, Object> dept = new LinkedHashMap<>();
            dept.put("deptId", deptId);
            dept.put("deptName", deptName);
            row.put("dept", dept);
        }
    }

    private List<Long> roleIdList(Connection c, long userId) throws SQLException {
        List<Map<String, Object>> rows = SysSql.rows(c,
                "SELECT role_id AS \"roleId\" FROM sys_user_role WHERE user_id = ?", userId);
        List<Long> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(longOf(row.get("roleId"), 0L));
        }
        return out;
    }

    private String roleIdsOf(Connection c, long userId) throws SQLException {
        List<Long> ids = roleIdList(c, userId);
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    private String postIdsOf(Connection c, long userId) throws SQLException {
        List<Map<String, Object>> rows = SysSql.rows(c,
                "SELECT post_id AS \"postId\" FROM sys_user_post WHERE user_id = ?", userId);
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> row : rows) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(longOf(row.get("postId"), 0L));
        }
        return sb.toString();
    }

    private List<Map<String, Object>> assignedRoles(Connection c, long userId) throws SQLException {
        return SysSql.rows(c,
                "SELECT r.role_id AS \"roleId\", r.role_name AS \"roleName\", r.role_key AS \"roleKey\""
                        + " FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id"
                        + " WHERE ur.user_id = ?", userId);
    }

    private List<Map<String, Object>> assignedPosts(Connection c, long userId) throws SQLException {
        return SysSql.rows(c,
                "SELECT p.post_id AS \"postId\", p.post_name AS \"postName\""
                        + " FROM sys_user_post up JOIN sys_post p ON p.post_id = up.post_id"
                        + " WHERE up.user_id = ?", userId);
    }

    /** 全量替换用户角色：先删后插。 */
    private int replaceUserRoles(Connection c, long userId, Object roleIdsRaw) {
        List<Long> ids = idList(roleIdsRaw);
        try {
            SysSql.update(c, "DELETE FROM sys_user_role WHERE user_id = ?", userId);
            for (Long roleId : ids) {
                SysSql.update(c,
                        "INSERT INTO sys_user_role (user_id, role_id) VALUES (?,?)", userId, roleId);
            }
            return ids.size();
        } catch (SQLException e) {
            throw failed("保存用户角色失败", e);
        }
    }

    private void replaceUserPosts(Connection c, long userId, Object postIdsRaw) {
        List<Long> ids = idList(postIdsRaw);
        try {
            SysSql.update(c, "DELETE FROM sys_user_post WHERE user_id = ?", userId);
            for (Long postId : ids) {
                SysSql.update(c,
                        "INSERT INTO sys_user_post (user_id, post_id) VALUES (?,?)", userId, postId);
            }
        } catch (SQLException e) {
            throw failed("保存用户岗位失败", e);
        }
    }

    private String ancestorsOf(Connection c, long parentId) throws SQLException {
        if (parentId <= 0) {
            return "0";
        }
        Map<String, Object> parent = SysSql.one(c,
                "SELECT ancestors AS \"ancestors\" FROM sys_dept WHERE dept_id = ?", parentId);
        String base = parent == null || parent.get("ancestors") == null
                ? "0" : String.valueOf(parent.get("ancestors"));
        return base + "," + parentId;
    }

    private int batchSort(String table, String idColumn, String ids, String orders) {
        if (StringUtils.isBlank(ids) || StringUtils.isBlank(orders)) {
            throw invalid("没有检测到排序修改");
        }
        String[] idArr = ids.split(",");
        String[] orderArr = orders.split(",");
        if (idArr.length != orderArr.length) {
            throw invalid("排序参数数量不一致");
        }
        try (Connection c = dataSource.getConnection()) {
            for (int i = 0; i < idArr.length; i++) {
                SysSql.update(c, "UPDATE " + table + " SET order_num = ? WHERE " + idColumn + " = ?",
                        Integer.parseInt(orderArr[i].trim()), Long.parseLong(idArr[i].trim()));
            }
            return idArr.length;
        } catch (SQLException | NumberFormatException e) {
            throw failed("保存排序失败", e);
        }
    }

    private String joinedNames(Connection c, String sql, long userId) throws SQLException {
        List<Map<String, Object>> rows = SysSql.rows(c, sql, userId);
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> row : rows) {
            Object v = row.values().iterator().next();
            if (v != null) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(v);
            }
        }
        return sb.toString();
    }

    /** 平铺列表 → 树。 */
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

    private void appendDateRange(StringBuilder where, List<Object> args,
                                 Map<String, String> query, String column) {
        String begin = firstNonNull(query.get("params[beginTime]"), query.get("beginTime"));
        String end = firstNonNull(query.get("params[endTime]"), query.get("endTime"));
        if (notBlank(begin)) {
            where.append(" AND ").append(column).append(" >= ?::timestamp");
            args.add(begin);
        }
        if (notBlank(end)) {
            where.append(" AND ").append(column).append(" <= ?::timestamp");
            args.add(end);
        }
    }

    private void requireSameTenant(Object ownerTenantId, Long actingTenantId) {
        if (!tenantScoped(actingTenantId)) {
            return;
        }
        long owner = longOf(ownerTenantId, -1L);
        if (owner != actingTenantId) {
            // 与 DatasetGuard 同一口径：越权与不存在都回 404，避免按状态码探测
            throw notFound("对象不存在或不属于当前租户");
        }
    }

    private boolean tenantScoped(Long actingTenantId) {
        return actingTenantId != null && actingTenantId > 0;
    }

    private static boolean notBlank(String s) {
        return StringUtils.isNotBlank(s);
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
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

    private static Long longOrNull(Object v) {
        long x = longOf(v, 0L);
        return x > 0 ? x : null;
    }

    private static int intOf(Object v, int def) {
        long x = longOf(v, def);
        return (int) x;
    }

    /** 前端既可能传数组也可能传逗号串（修改用数组、分配角色用字符串），两种都收 */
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

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响已经完成的写入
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
