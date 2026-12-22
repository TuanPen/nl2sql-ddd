package vip.changpeng.nl2sql.trigger.http.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.io.IOException;
import java.util.Optional;

/** 管理台鉴权：把 Authorization: Bearer <token> 换成登录身份。 */
@Slf4j
@Component
@Order(-95)
public class AdminAuthFilter extends OncePerRequestFilter {

    /** 管理面前缀。 */
    public static final String ADMIN_PREFIX = "/api/admin/";

    /** 基座（若依）风格的路径前缀。 */
    private static final String[] LEGACY_PREFIXES = {"/system/", "/monitor/"};

    /** 只此一个无前缀的端点：登录后取侧栏路由，同样要求登录 */
    private static final String ROUTERS_PATH = "/getRouters";

    /** 免鉴权白名单（精确前缀）。 */
    private static final String[] WHITELIST = {
            "/api/admin/auth/login",
            "/api/admin/auth/logout"
    };

    /** 会话续期的节流窗口：每 5 分钟最多写一次 TTL，避免每个请求一次 Redis 写 */
    private static final long TOUCH_INTERVAL_MS = 5 * 60 * 1000L;

    private final ISessionPort sessionPort;

    private final ObjectMapper json;

    public AdminAuthFilter(ISessionPort sessionPort, ObjectMapper json) {
        this.sessionPort = sessionPort;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return true;
        }
        boolean covered = uri.startsWith(ADMIN_PREFIX) || ROUTERS_PATH.equals(uri);
        if (!covered) {
            for (String prefix : LEGACY_PREFIXES) {
                if (uri.startsWith(prefix)) {
                    covered = true;
                    break;
                }
            }
        }
        if (!covered) {
            return true;
        }
        for (String allowed : WHITELIST) {
            if (uri.startsWith(allowed)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // CORS 预检不带 Authorization（浏览器规范），拦下来会让所有跨域调用直接失败。
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        try {
            String token = bearer(request);
            if (token == null) {
                writeUnauthorized(response, "缺少登录凭证",
                        "请先 POST /api/admin/auth/login 登录，并在 Authorization 头带 Bearer token");
                return;
            }
            Optional<LoginUserVO> session = sessionPort.load(token);
            if (session.isEmpty()) {
                // 过期、登出、被踢 —— 全部同一个回答。
                writeUnauthorized(response, "登录已失效，请重新登录",
                        "会话已过期或已被登出；重新登录即可");
                return;
            }
            AdminContext.set(session.get());
            touchThrottled(token);
            chain.doFilter(request, response);
        } catch (IllegalStateException e) {
            // 会话服务（Redis）不可用。
            log.error("管理台鉴权失败（会话服务不可用）: {}", e.getMessage());
            writeServiceUnavailable(response);
        } finally {
            // 线程池复用：不清理会把上一个人的身份漏给下一个请求， 而那种错法在相邻两个请求之间看不出来（都是合法身份，只是张冠李戴）
            AdminContext.clear();
        }
    }

    /** 取 Bearer。 */
    private String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.isBlank(header)) {
            return null;
        }
        String value = header.trim();
        int sp = value.indexOf(' ');
        if (sp <= 0 || !"bearer".equalsIgnoreCase(value.substring(0, sp))) {
            return null;
        }
        String token = value.substring(sp + 1).trim();
        return token.isEmpty() ? null : token;
    }

    /** 续期节流。 */
    private void touchThrottled(String token) {
        long now = System.currentTimeMillis();
        Long last = lastTouch.get(token);
        if (last != null && now - last < TOUCH_INTERVAL_MS) {
            return;
        }
        lastTouch.put(token, now);
        // 超过一万个令牌时清一次：条目本身很小，但一直只增不减会慢慢涨
        if (lastTouch.size() > 10_000) {
            lastTouch.clear();
        }
        try {
            sessionPort.touch(token, 12 * 3600L);
        } catch (RuntimeException e) {
            // 续期失败只是让它按时过期，不该影响本次请求
            log.debug("会话续期失败: {}", e.getMessage());
        }
    }

    /** token → 上次续期时刻。 */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> lastTouch =
            new java.util.concurrent.ConcurrentHashMap<>();

    private void writeUnauthorized(HttpServletResponse response, String error, String hint)
            throws IOException {
        write(response, 401, error, hint, "UNAUTHORIZED");
    }

    private void writeServiceUnavailable(HttpServletResponse response) throws IOException {
        write(response, 503, "会话服务暂时不可用", "请稍后重试；持续失败请联系平台运维", "UNAVAILABLE");
    }

    /** 写错误响应。 */
    private void write(HttpServletResponse response, int status, String error,
                       String hint, String stage) throws IOException {
        response.setStatus(status);
        // 明确 UTF-8：不写的话部分客户端按 ISO-8859-1 解，中文提示变乱码
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getWriter(),
                java.util.Map.of("error", error, "hint", hint, "stage", stage));
        response.getWriter().flush();
    }
}
