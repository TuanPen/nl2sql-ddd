package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import vip.changpeng.nl2sql.cases.sys.ISysAuditCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Map;

/** 操作日志：把管理面的写请求记进 sys_oper_log。 */
@Slf4j
@Component
public class OperLogInterceptor implements HandlerInterceptor {

    private static final String ATTR_START = "nl2sql.operlog.start";

    /** 路径 → 动作名。 */
    private static final Map<String, String> TITLES = Map.ofEntries(
            Map.entry("/system/user", "用户管理"),
            Map.entry("/system/role", "角色管理"),
            Map.entry("/system/menu", "菜单管理"),
            Map.entry("/system/dept", "组织管理"),
            Map.entry("/system/post", "岗位管理"),
            Map.entry("/system/dict", "字典管理"),
            Map.entry("/system/config", "参数管理"),
            Map.entry("/system/notice", "通知公告"),
            Map.entry("/monitor/online", "在线用户"),
            Map.entry("/monitor/operlog", "操作日志"),
            Map.entry("/monitor/logininfor", "登录日志"),
            Map.entry("/monitor/cache", "缓存监控"),
            Map.entry("/api/admin/datasets", "数据集"),
            Map.entry("/api/admin/datasources", "数据源"),
            Map.entry("/api/admin/tenants", "租户"),
            Map.entry("/api/admin/apps", "开放应用")
    );

    private final ISysAuditCase auditCase;

    public OperLogInterceptor(ISysAuditCase auditCase) {
        this.auditCase = auditCase;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (shouldSkip(request)) {
            return true;
        }
        request.setAttribute(ATTR_START, System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        if (shouldSkip(request) || !(handler instanceof HandlerMethod method)) {
            return;
        }
        Object start = request.getAttribute(ATTR_START);
        long cost = start instanceof Long s ? System.currentTimeMillis() - s : 0L;
        LoginUserVO user = AdminContext.get();
        String uri = request.getRequestURI();
        try {
            auditCase.recordOper(
                    titleOf(uri),
                    businessTypeOf(request.getMethod()),
                    method.getMethod().getDeclaringClass().getSimpleName()
                            + "#" + method.getMethod().getName(),
                    request.getMethod(),
                    user == null ? "匿名" : user.getUserName(),
                    null,
                    uri + (request.getQueryString() == null ? "" : "?" + request.getQueryString()),
                    clientIp(request),
                    null,
                    ex == null ? 0 : 1,
                    ex == null ? null : ex.getMessage(),
                    cost,
                    user == null ? null : user.getTenantId());
        } catch (RuntimeException e) {
            // 审计失败不影响响应：审计是旁路
            log.warn("记录操作日志失败: {}", e.getMessage());
        }
    }

    private boolean shouldSkip(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return true;
        }
        // 登录/登出另有登录日志；OPTIONS 是预检
        if (uri.startsWith("/api/admin/auth/")) {
            return true;
        }
        String method = request.getMethod();
        return "GET".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method)
                || "HEAD".equalsIgnoreCase(method);
    }

    private String titleOf(String uri) {
        for (Map.Entry<String, String> entry : TITLES.entrySet()) {
            if (uri.startsWith(entry.getKey())) {
                return entry.getValue();
            }
        }
        return uri;
    }

    private int businessTypeOf(String method) {
        if ("POST".equalsIgnoreCase(method)) {
            return 1;
        }
        if ("PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method)) {
            return 2;
        }
        if ("DELETE".equalsIgnoreCase(method)) {
            return 3;
        }
        return 0;
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) {
            return real.trim();
        }
        return request.getRemoteAddr();
    }
}
