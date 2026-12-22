package vip.changpeng.nl2sql.trigger.http.openapi;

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
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.IRateLimitPort;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ITenantStatePort;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiIssuedTokenVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiTokenStateVO;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;
import vip.changpeng.nl2sql.types.common.OpenApiConstants;
import vip.changpeng.nl2sql.types.common.TenantContext;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 开放平台鉴权：把 Authorization: Bearer <token> 换成 应用 + 租户 + 域 + scope 四件事，然后交给业务端点。 */
@Slf4j
@Component
@Order(-88)
public class OpenApiAuthFilter extends OncePerRequestFilter {

    /** last_used_at 的写入节流窗口。 */
    private static final long TOUCH_INTERVAL_MS = 60_000L;

    private final IOpenApiTokenService tokens;

    private final IRateLimitPort rateLimiter;

    private final IOpenAppRepository apps;

    private final ITenantStatePort tenants;

    private final ObjectMapper json;

    /** appId → 上次写 last_used_at 的时刻。 */
    private final Map<Long, Long> lastTouch = new ConcurrentHashMap<>();

    public OpenApiAuthFilter(IOpenApiTokenService tokens, IRateLimitPort rateLimiter,
                             IOpenAppRepository apps, ITenantStatePort tenants, ObjectMapper json) {
        this.tokens = tokens;
        this.rateLimiter = rateLimiter;
        this.apps = apps;
        this.tenants = tenants;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith(OpenApiConstants.PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // CORS 预检不带 Authorization（浏览器规范如此），拦下来会让所有跨域调用直接失败
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        // 对外承诺的排障句柄。
        String requestId = requestId(request);
        response.setHeader(OpenApiConstants.HEADER_REQUEST_ID, requestId);

        // 换 token / 吊销还没有令牌，它们的客户端凭证认证在 Controller 里做。
        if (request.getRequestURI().startsWith(OpenApiConstants.OAUTH_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        try {
            OpenApiPrincipalVO principal = authenticate(request, response, requestId);
            OpenApiContext.set(principal);
            // 两个上下文都写：TenantContext 是"谁的数据"， OpenApiContext 是"哪个应用"。
            TenantContext.set(principal.getTenantId(), principal.getTenantId());

            long waitMs = rateLimiter.acquireMillis(principal.getAppId(), principal.getQps());
            if (waitMs > 0) {
                long retryAfter = Math.max(1, (waitMs + 999) / 1000);
                // Retry-After 用秒（HTTP 规定），而限流器算的是毫秒精度：向上取整， 否则 5 QPS 下算出的 40ms 会被写成 0 秒，客户端立刻重试反而放大压力
                response.setHeader("Retry-After", String.valueOf(retryAfter));
                throw new OpenApiException(
                        vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiErrorEnumVO.RATE_LIMITED,
                        "请求过于频繁（应用配额 " + principal.getQps() + " QPS）",
                        "请按 Retry-After 秒数退避后重试；持续超限请联系平台调整配额");
            }

            chain.doFilter(request, response);
        } catch (OpenApiException e) {
            OpenApiErrors.write(response, json, e);
        } finally {
            // 线程池复用：不清理会把上一个应用的身份漏给下一个请求， 而那种错法在同一线程的相邻两个请求之间看不出来（都是合法身份，只是张冠李戴）
            OpenApiContext.clear();
            TenantContext.clear();
        }
    }

    /** 校验令牌并组装身份。 */
    private OpenApiPrincipalVO authenticate(HttpServletRequest request, HttpServletResponse response,
                                            String requestId) {
        String raw = bearer(request);
        if (raw == null) {
            throw OpenApiException.unauthorized("缺少 access_token",
                    "请带 Authorization: Bearer <access_token>；令牌用 POST /openapi/v1/oauth/token 换取"
                            + "（requestId=" + requestId + "）");
        }

        Optional<OpenApiTokenStateVO> verified = tokens.verify(raw);
        if (verified.isEmpty()) {
            // 过期、被吊销、被批量失效、或者根本不是我们的令牌 —— 全部同一个回答。
            throw OpenApiException.unauthorized("access_token 无效或已过期",
                    "重新换一张令牌后重试；仍失败请确认应用未被停用、秘钥未被重置"
                            + "（requestId=" + requestId + "）");
        }
        OpenApiTokenStateVO state = verified.get();

        OpenAppEntity app = apps.findById(state.getAppId());
        if (app == null || OpenAppEntity.DEL_YES.equals(app.getDelFlag())) {
            // 应用已删除但令牌还在（删之前没清干净、或删与调用并发）：视为无效并顺手清掉， 避免它继续以"未知应用"的形态在 Redis 里躺着
            tokens.revoke(raw);
            throw OpenApiException.unauthorized("access_token 无效或已过期",
                    "应用已不存在，请联系平台（requestId=" + requestId + "）");
        }
        if (!OpenAppEntity.STATUS_ENABLED.equals(app.getStatus())) {
            throw OpenApiException.unauthorized("应用已停用",
                    "该应用已被平台停用，所有令牌均已失效。请联系平台管理员（requestId=" + requestId + "）");
        }

        // 租户停用/到期：给 403 而不是 401。
        if (!tenants.active(app.getTenantId())) {
            throw OpenApiException.tenantDisabled("所属租户已停用或已过期",
                    "历史数据仍可查，但问答已停止。请联系平台管理员续期（requestId=" + requestId + "）");
        }

        long absoluteLeft = tokens.absoluteLeftSeconds(state);
        long idleLeft = Math.min(tokens.idleLeftSeconds(raw), absoluteLeft);
        response.setHeader(OpenApiConstants.HEADER_EXPIRES_IN, String.valueOf(idleLeft));
        response.setHeader(OpenApiConstants.HEADER_ABSOLUTE_LEFT, String.valueOf(absoluteLeft));

        touch(app.getId());
        return OpenApiPrincipalVO.builder()
                .appId(app.getId())
                .appName(app.getName())
                .clientId(app.getClientId())
                .tenantId(app.getTenantId())
                .datasetCode(app.getDatasetCode())
                .scopes(app.getScopes())
                .qps(app.getQps())
                .userRef(normalizeUserRef(request.getHeader(OpenApiConstants.HEADER_USER_REF)))
                .tokenHash(hashOf(raw))
                .idleLeftSeconds(idleLeft)
                .absoluteLeftSeconds(absoluteLeft)
                .uiTitle(app.effectiveUiTitle(OpenApiConstants.DEFAULT_UI_TITLE))
                .uiWelcome(app.effectiveUiWelcome(OpenApiConstants.DEFAULT_UI_WELCOME))
                .uiPlaceholder(app.effectiveUiPlaceholder(OpenApiConstants.DEFAULT_UI_PLACEHOLDER))
                // 可见列白名单随身份一起带出去：令牌里只存"是谁"， 而"能看哪些列"是配置，每次请求都要按当前配置生效 （改了白名单应当立即生效，不需要等令牌过期）
                .visibleColumns(app.getVisibleColumns())
                .build();
    }

    /** 从 Authorization 头取 Bearer。 */
    private String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.isBlank(header)) {
            return null;
        }
        String value = header.trim();
        int sp = value.indexOf(' ');
        if (sp <= 0) {
            return null;
        }
        if (!"bearer".equalsIgnoreCase(value.substring(0, sp))) {
            return null;
        }
        String token = value.substring(sp + 1).trim();
        return token.isEmpty() ? null : token;
    }

    private void touch(long appId) {
        long now = System.currentTimeMillis();
        Long prev = lastTouch.get(appId);
        if (prev != null && now - prev < TOUCH_INTERVAL_MS) {
            return;
        }
        lastTouch.put(appId, now);
        try {
            apps.touchLastUsed(appId);
        } catch (RuntimeException e) {
            // 只是展示值：写不进去不该让第三方拿不到答案
            log.debug("刷新 last_used_at 失败: appId={} err={}", appId, e.getMessage());
        }
    }

    /** 优先复用调用方带来的 X-Request-Id（便于两边对账），没有则生成一个短 id */
    private String requestId(HttpServletRequest request) {
        String given = request.getHeader(OpenApiConstants.HEADER_REQUEST_ID);
        if (StringUtils.isNotBlank(given) && given.length() <= 64) {
            return given.trim();
        }
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** 只用于日志的令牌摘要（前 12 位）。 */
    private String hashOf(String raw) {
        return raw.length() <= 12 ? "***" : raw.substring(0, 8) + "***";
    }

    /** 终端用户标识：只做审计标注。 */
    private String normalizeUserRef(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String cleaned = raw.replaceAll("[\\r\\n\\t]", " ").trim();
        return cleaned.length() <= 64 ? cleaned : cleaned.substring(0, 64);
    }
}
