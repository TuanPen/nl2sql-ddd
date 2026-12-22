package vip.changpeng.nl2sql.cases.sys.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.sys.IMonitorCase;
import vip.changpeng.nl2sql.cases.sys.SysSql;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ILoginFailGuard;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO;
import vip.changpeng.nl2sql.domain.monitor.adapter.port.ICacheAdminPort;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.net.InetAddress;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 监控五页的实现。 */
@Service
public class MonitorCaseImpl implements IMonitorCase {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final DataSource dataSource;

    private final ISessionPort sessionPort;

    private final ICacheAdminPort cachePort;

    private final ILoginFailGuard loginFailGuard;

    public MonitorCaseImpl(DataSource dataSource, ISessionPort sessionPort,
                           ICacheAdminPort cachePort, ILoginFailGuard loginFailGuard) {
        this.dataSource = dataSource;
        this.sessionPort = sessionPort;
        this.cachePort = cachePort;
        this.loginFailGuard = loginFailGuard;
    }

    // 在线用户

    @Override
    public Map<String, Object> onlineUsers(Map<String, String> query) {
        List<OnlineUserVO> sessions = sessionPort.listOnline();
        Map<Long, Map<String, Object>> lastLogin = lastLogins(sessions);
        List<Map<String, Object>> rows = new ArrayList<>();
        String userNameFilter = query.get("userName");
        String ipFilter = query.get("ipaddr");
        for (OnlineUserVO session : sessions) {
            Map<String, Object> audit = lastLogin.get(session.getUserId());
            String ipaddr = audit == null ? null : str(audit.get("ipaddr"));
            if (StringUtils.isNotBlank(userNameFilter)
                    && !contains(session.getUserName(), userNameFilter)) {
                continue;
            }
            if (StringUtils.isNotBlank(ipFilter) && !contains(ipaddr, ipFilter)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tokenId", session.getTokenId());
            row.put("userId", session.getUserId());
            row.put("userName", session.getUserName());
            row.put("nickName", session.getNickName());
            row.put("deptName", audit == null ? null : audit.get("deptName"));
            row.put("ipaddr", ipaddr);
            row.put("loginLocation", audit == null ? null : audit.get("loginLocation"));
            row.put("browser", audit == null ? null : audit.get("browser"));
            row.put("os", audit == null ? null : audit.get("os"));
            row.put("loginTime", audit == null ? null : audit.get("loginTime"));
            rows.add(row);
        }
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        int from = Math.min((pageNum - 1) * pageSize, rows.size());
        int to = Math.min(from + pageSize, rows.size());
        return table(new ArrayList<>(rows.subList(from, to)), rows.size());
    }

    @Override
    public int forceLogout(String tokenId) {
        if (StringUtils.isBlank(tokenId)) {
            throw invalid("缺少 tokenId");
        }
        sessionPort.remove(tokenId);
        return 1;
    }

    // 操作日志

    @Override
    public Map<String, Object> operLogs(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("title"))) {
            where.append(" AND title LIKE ?");
            args.add(SysSql.like(query.get("title")));
        }
        if (notBlank(query.get("operName"))) {
            where.append(" AND oper_name LIKE ?");
            args.add(SysSql.like(query.get("operName")));
        }
        if (notBlank(query.get("businessType"))) {
            where.append(" AND business_type = ?");
            args.add(query.get("businessType"));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        appendRange(where, args, query, "oper_time");
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_oper_log" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT oper_id AS \"operId\", title AS \"title\", business_type AS \"businessType\","
                            + " method AS \"method\", request_method AS \"requestMethod\","
                            + " operator_type AS \"operatorType\", oper_name AS \"operName\","
                            + " dept_name AS \"deptName\", oper_url AS \"operUrl\", oper_ip AS \"operIp\","
                            + " oper_location AS \"operLocation\", oper_param AS \"operParam\","
                            + " json_result AS \"jsonResult\", status AS \"status\","
                            + " error_msg AS \"errorMsg\", cost_time AS \"costTime\","
                            + " to_char(oper_time,'YYYY-MM-DD HH24:MI:SS') AS \"operTime\""
                            + " FROM sys_oper_log" + where + " ORDER BY oper_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询操作日志失败", e);
        }
    }

    @Override
    public int deleteOperLogs(List<Long> operIds) {
        if (operIds == null || operIds.isEmpty()) {
            throw invalid("没有选中任何日志");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_oper_log WHERE oper_id IN ("
                    + SysSql.placeholders(operIds.size()) + ")", operIds.toArray());
        } catch (SQLException e) {
            throw failed("删除操作日志失败", e);
        }
    }

    @Override
    public int cleanOperLogs() {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_oper_log");
        } catch (SQLException e) {
            throw failed("清空操作日志失败", e);
        }
    }

    // 登录日志

    @Override
    public Map<String, Object> loginInfos(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("userName"))) {
            where.append(" AND user_name LIKE ?");
            args.add(SysSql.like(query.get("userName")));
        }
        if (notBlank(query.get("ipaddr"))) {
            where.append(" AND ipaddr LIKE ?");
            args.add(SysSql.like(query.get("ipaddr")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        appendRange(where, args, query, "login_time");
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_logininfor" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT info_id AS \"infoId\", user_name AS \"userName\", ipaddr AS \"ipaddr\","
                            + " login_location AS \"loginLocation\", browser AS \"browser\", os AS \"os\","
                            + " status AS \"status\", msg AS \"msg\","
                            + " to_char(login_time,'YYYY-MM-DD HH24:MI:SS') AS \"loginTime\""
                            + " FROM sys_logininfor" + where
                            + " ORDER BY info_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询登录日志失败", e);
        }
    }

    @Override
    public int deleteLoginInfos(List<Long> infoIds) {
        if (infoIds == null || infoIds.isEmpty()) {
            throw invalid("没有选中任何日志");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_logininfor WHERE info_id IN ("
                    + SysSql.placeholders(infoIds.size()) + ")", infoIds.toArray());
        } catch (SQLException e) {
            throw failed("删除登录日志失败", e);
        }
    }

    @Override
    public int cleanLoginInfos() {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_logininfor");
        } catch (SQLException e) {
            throw failed("清空登录日志失败", e);
        }
    }

    @Override
    public int unlock(String userName) {
        if (StringUtils.isBlank(userName)) {
            throw invalid("缺少登录名");
        }
        loginFailGuard.clear(userName);
        return 1;
    }

    // 服务器

    @Override
    public Map<String, Object> serverInfo() {
        Map<String, Object> out = new LinkedHashMap<>();

        Runtime runtime = Runtime.getRuntime();
        long jvmTotal = runtime.totalMemory();
        long jvmMax = runtime.maxMemory();
        long jvmFree = runtime.freeMemory();
        long jvmUsed = jvmTotal - jvmFree;
        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("total", mb(jvmTotal));
        jvm.put("max", mb(jvmMax));
        jvm.put("free", mb(jvmFree));
        jvm.put("used", mb(jvmUsed));
        jvm.put("usage", percent(jvmUsed, jvmMax));
        jvm.put("name", System.getProperty("java.vm.name"));
        jvm.put("version", System.getProperty("java.version"));
        jvm.put("home", System.getProperty("java.home"));
        jvm.put("inputArgs", inputArgs());
        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        jvm.put("startTime", TIME_FMT.format(Instant.ofEpochMilli(runtimeBean.getStartTime())));
        jvm.put("runTime", duration(runtimeBean.getUptime()));
        out.put("jvm", jvm);

        java.lang.management.OperatingSystemMXBean bean =
                ManagementFactory.getOperatingSystemMXBean();
        long totalMem = 0;
        long freeMem = 0;
        double cpuLoad = -1;
        if (bean instanceof com.sun.management.OperatingSystemMXBean sun) {
            totalMem = sun.getTotalMemorySize();
            freeMem = sun.getFreeMemorySize();
            cpuLoad = sun.getCpuLoad();
        }
        Map<String, Object> mem = new LinkedHashMap<>();
        mem.put("total", gb(totalMem));
        mem.put("used", gb(Math.max(0, totalMem - freeMem)));
        mem.put("free", gb(freeMem));
        mem.put("usage", percent(Math.max(0, totalMem - freeMem), totalMem));
        out.put("mem", mem);

        Map<String, Object> cpu = new LinkedHashMap<>();
        cpu.put("cpuNum", Runtime.getRuntime().availableProcessors());
        int used = cpuLoad < 0 ? 0 : (int) Math.round(cpuLoad * 100);
        cpu.put("used", used);
        cpu.put("sys", 0);
        cpu.put("free", Math.max(0, 100 - used));
        // 如实说明：JDK 只暴露总负载，没有用户态/内核态的拆分
        cpu.put("note", "sys 固定为 0：JDK 只提供总 CPU 负载，无法拆分用户态与内核态");
        out.put("cpu", cpu);

        Map<String, Object> sys = new LinkedHashMap<>();
        sys.put("computerName", hostName());
        sys.put("computerIp", hostIp());
        sys.put("osName", System.getProperty("os.name"));
        sys.put("osArch", System.getProperty("os.arch"));
        sys.put("userDir", System.getProperty("user.dir"));
        out.put("sys", sys);

        out.put("sysFiles", disks());
        return out;
    }

    // 缓存

    @Override
    public Map<String, Object> cacheOverview() {
        return cachePort.overview();
    }

    @Override
    public List<Map<String, Object>> cacheNames() {
        return cachePort.names();
    }

    @Override
    public List<String> cacheKeys(String cacheName) {
        return cachePort.keys(cacheName);
    }

    @Override
    public String cacheValue(String cacheName, String cacheKey) {
        return cachePort.value(cacheName, cacheKey);
    }

    @Override
    public long clearCacheName(String cacheName) {
        return cachePort.clearCacheName(cacheName);
    }

    @Override
    public long clearCacheKey(String cacheName, String cacheKey) {
        return cachePort.clearCacheKey(cacheName, cacheKey);
    }

    @Override
    public long clearAllCache() {
        return cachePort.clearAll();
    }

    // 内部

    /** 每个用户最近一次成功登录的审计信息，用来补 ip / 浏览器 / 系统 / 登录时间 */
    private Map<Long, Map<String, Object>> lastLogins(List<OnlineUserVO> sessions) {
        Map<Long, Map<String, Object>> out = new LinkedHashMap<>();
        if (sessions.isEmpty()) {
            return out;
        }
        List<Object> args = new ArrayList<>();
        for (OnlineUserVO session : sessions) {
            if (session.getUserName() != null) {
                args.add(session.getUserName());
            }
        }
        if (args.isEmpty()) {
            return out;
        }
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT DISTINCT ON (l.user_name) l.user_name AS \"userName\","
                            + " l.ipaddr AS \"ipaddr\", l.login_location AS \"loginLocation\","
                            + " l.browser AS \"browser\", l.os AS \"os\","
                            + " to_char(l.login_time,'YYYY-MM-DD HH24:MI:SS') AS \"loginTime\","
                            + " d.dept_name AS \"deptName\""
                            + " FROM sys_logininfor l"
                            + " LEFT JOIN sys_user u ON u.user_name = l.user_name"
                            + " LEFT JOIN sys_dept d ON d.dept_id = u.dept_id"
                            + " WHERE l.status = '0' AND l.user_name IN ("
                            + SysSql.placeholders(args.size()) + ")"
                            + " ORDER BY l.user_name, l.login_time DESC",
                    args.toArray());
            for (Map<String, Object> row : rows) {
                Long userId = userIdOf(sessions, str(row.get("userName")));
                if (userId != null) {
                    out.put(userId, row);
                }
            }
        } catch (SQLException e) {
            // 补不到审计信息就只显示用户名——在线列表本身仍然有用
            return out;
        }
        return out;
    }

    private Long userIdOf(List<OnlineUserVO> sessions, String userName) {
        for (OnlineUserVO session : sessions) {
            if (userName != null && userName.equals(session.getUserName())) {
                return session.getUserId();
            }
        }
        return null;
    }

    private List<Map<String, Object>> disks() {
        List<Map<String, Object>> out = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) {
            return out;
        }
        for (File root : roots) {
            long total = root.getTotalSpace();
            if (total <= 0) {
                continue;
            }
            long free = root.getFreeSpace();
            long used = total - free;
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("dirName", root.getAbsolutePath());
            one.put("sysTypeName", "本地磁盘");
            one.put("typeName", root.getAbsolutePath());
            one.put("total", gb(total));
            one.put("free", gb(free));
            one.put("used", gb(used));
            one.put("usage", percent(used, total));
            out.add(one);
        }
        return out;
    }

    private String inputArgs() {
        return ManagementFactory.getRuntimeMXBean().getInputArguments().toString();
    }

    private String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return System.getenv("COMPUTERNAME");
        }
    }

    private String hostIp() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private static String duration(long millis) {
        long days = millis / 86400000L;
        long hours = millis % 86400000L / 3600000L;
        long minutes = millis % 3600000L / 60000L;
        return days + "天" + hours + "小时" + minutes + "分钟";
    }

    private static double gb(long bytes) {
        return Math.round(bytes / 1024.0 / 1024 / 1024 * 10) / 10.0;
    }

    private static double mb(long bytes) {
        return Math.round(bytes / 1024.0 / 1024 * 10) / 10.0;
    }

    private static double percent(long used, long total) {
        if (total <= 0) {
            return 0;
        }
        return Math.round(used * 1000.0 / total) / 10.0;
    }

    private void appendRange(StringBuilder where, List<Object> args,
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

    private Map<String, Object> table(List<Map<String, Object>> rows, long total) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("total", total);
        return out;
    }

    private static boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase().contains(keyword.toLowerCase());
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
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

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static AppException invalid(String message) {
        return new AppException(MetaErrorStageEnumVO.INPUT.getCode(), message, (String) null);
    }

    private static AppException failed(String message, Exception cause) {
        return new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(),
                message + "：" + cause.getMessage(), cause);
    }
}
