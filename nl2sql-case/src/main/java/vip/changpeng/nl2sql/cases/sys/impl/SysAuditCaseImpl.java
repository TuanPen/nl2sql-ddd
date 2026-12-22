package vip.changpeng.nl2sql.cases.sys.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.cases.sys.ISysAuditCase;
import vip.changpeng.nl2sql.cases.sys.SysSql;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/** 审计写入的实现。 */
@Slf4j
@Service
public class SysAuditCaseImpl implements ISysAuditCase {

    private final DataSource dataSource;

    public SysAuditCaseImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void recordLogin(String userName, boolean success, String reason,
                            String ip, String userAgent, Long tenantId) {
        try (Connection c = dataSource.getConnection()) {
            SysSql.update(c,
                    "INSERT INTO sys_logininfor (user_name, ipaddr, login_location, browser, os,"
                            + " status, msg, login_time, tenant_id)"
                            + " VALUES (?,?,?,?,?,?,?,now(),?)",
                    trim(userName, 50), trim(ip, 128), locationOf(ip, userAgent),
                    browserOf(userAgent), osOf(userAgent),
                    success ? "0" : "1", trim(reason, 255), tenantId);
        } catch (SQLException | RuntimeException e) {
            log.warn("写登录日志失败（不影响登录）: {}", e.getMessage());
        }
    }

    @Override
    public void recordOper(String title, int businessType, String method, String requestMethod,
                           String operName, String deptName, String url, String ip,
                           String param, int status, String errorMsg, long costMs, Long tenantId) {
        try (Connection c = dataSource.getConnection()) {
            SysSql.update(c,
                    "INSERT INTO sys_oper_log (title, business_type, method, request_method,"
                            + " operator_type, oper_name, dept_name, oper_url, oper_ip,"
                            + " oper_location, oper_param, json_result, status, error_msg,"
                            + " oper_time, cost_time, tenant_id, operator_tenant_id)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,now(),?,?,?)",
                    trim(title, 50), businessType, trim(method, 200), trim(requestMethod, 10),
                    1, trim(operName, 50), trim(deptName, 50), trim(url, 255), trim(ip, 128),
                    locationOf(ip, null), trim(param, 2000), null,
                    status, trim(errorMsg, 2000), costMs, tenantId, tenantId);
        } catch (SQLException | RuntimeException e) {
            log.warn("写操作日志失败（不影响主流程）: {}", e.getMessage());
        }
    }

    // UA 解析

    /** 只做"能分得清 Chrome / Edge / Firefox / Safari"这一档。 */
    private static String browserOf(String ua) {
        if (ua == null || ua.isBlank()) {
            return "-";
        }
        String s = ua.toLowerCase();
        if (s.contains("edg/")) {
            return "Edge";
        }
        if (s.contains("chrome/")) {
            return "Chrome";
        }
        if (s.contains("firefox/")) {
            return "Firefox";
        }
        if (s.contains("safari/")) {
            return "Safari";
        }
        if (s.contains("curl") || s.contains("python")) {
            return "命令行";
        }
        return "其它";
    }

    private static String osOf(String ua) {
        if (ua == null || ua.isBlank()) {
            return "-";
        }
        String s = ua.toLowerCase();
        if (s.contains("windows")) {
            return "Windows";
        }
        if (s.contains("mac os")) {
            return "macOS";
        }
        if (s.contains("android")) {
            return "Android";
        }
        if (s.contains("iphone") || s.contains("ipad")) {
            return "iOS";
        }
        if (s.contains("linux")) {
            return "Linux";
        }
        return "其它";
    }

    private static String locationOf(String ip, String ua) {
        if (ip == null || ip.isBlank()) {
            return "未知";
        }
        if (ip.startsWith("127.") || ip.startsWith("192.168.") || ip.startsWith("10.")
                || ip.startsWith("172.16.") || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return "内网IP";
        }
        return "未知";
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
