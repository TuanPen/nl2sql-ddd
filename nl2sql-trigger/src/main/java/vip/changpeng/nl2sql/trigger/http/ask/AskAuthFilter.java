package vip.changpeng.nl2sql.trigger.http.ask;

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
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/** 问答面的登录门（/api/ask 与 /api/ask/stream）。 */
@Slf4j
@Component
@Order(-90)
public class AskAuthFilter extends OncePerRequestFilter {

    /** 问答面覆盖的路径（精确前缀）。 */
    private static final String[] ASK_PATHS = {"/api/ask", "/api/meta", "/api/history", "/api/lexicon",
            "/api/feedback"};

    private final ISessionPort sessionPort;

    private final ISseTicketPort ticketPort;

    private final ObjectMapper json;

    public AskAuthFilter(ISessionPort sessionPort, ISseTicketPort ticketPort, ObjectMapper json) {
        this.sessionPort = sessionPort;
        this.ticketPort = ticketPort;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return true;
        }
        for (String path : ASK_PATHS) {
            if (uri.startsWith(path)) {
                return false;
            }
        }
        // 只挡上面三个前缀。
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        try {
            Optional<LoginUserVO> identity = resolve(request);
            if (identity.isEmpty()) {
                writeUnauthorized(response);
                return;
            }
            AdminContext.set(identity.get());
            chain.doFilter(request, response);
        } catch (IllegalStateException e) {
            // 会话服务不可用不放行：它是唯一鉴权来源
            log.error("问答面鉴权失败（会话服务不可用）: {}", e.getMessage());
            write(response, 503, "会话服务暂时不可用", "请稍后重试；持续失败请联系平台运维", "UNAVAILABLE");
        } finally {
            AdminContext.clear();
        }
    }

    /** 解析身份。 */
    private Optional<LoginUserVO> resolve(HttpServletRequest request) {
        String token = bearer(request);
        if (token != null) {
            return sessionPort.load(token);
        }
        if (!isStream(request)) {
            return Optional.empty();
        }
        String ticket = request.getParameter("ticket");
        if (StringUtils.isBlank(ticket)) {
            return Optional.empty();
        }
        Optional<ISseTicketPort.Ticket> consumed = ticketPort.consume(ticket);
        if (consumed.isEmpty()) {
            return Optional.empty();
        }
        // 票据只带 userId，权限与会话信息要回会话/库里取。
        ISseTicketPort.Ticket t = consumed.get();
        return Optional.of(LoginUserVO.builder()
                .userId(t.getUserId())
                .tenantId(t.getTenantId())
                .permissions(java.util.Set.of())
                .build());
    }

    private boolean isStream(HttpServletRequest request) {
        return request.getRequestURI() != null && request.getRequestURI().endsWith("/stream");
    }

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

    /** 未登录的回答。 */
    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        write(response, 401, "请先登录", "先 POST /api/admin/auth/login 拿 token；"
                + "流式接口额外用 POST /api/admin/auth/sse-ticket 换一次性票据", "UNAUTHORIZED");
    }

    private void write(HttpServletResponse response, int status, String error,
                       String hint, String stage) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getWriter(), Map.of("error", error, "hint", hint, "stage", stage));
        response.getWriter().flush();
    }
}
