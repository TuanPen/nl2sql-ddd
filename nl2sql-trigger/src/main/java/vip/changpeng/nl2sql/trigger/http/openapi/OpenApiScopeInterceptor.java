package vip.changpeng.nl2sql.trigger.http.openapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

/** 按方法上的 RequireScope 校验 scope。 */
@Component
public class OpenApiScopeInterceptor implements HandlerInterceptor {

    private final ObjectMapper json;

    public OpenApiScopeInterceptor(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }
        // CORS 预检不带 Authorization，过滤器已经放行；这里也必须放行， 否则浏览器拿不到允许跨域的响应头，所有跨域调用在 OPTIONS 阶段就死了
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!(handler instanceof HandlerMethod method)) {
            // 静态资源、错误页转发等。
            return true;
        }
        RequireScope required = method.getMethodAnnotation(RequireScope.class);
        if (required == null) {
            OpenApiErrors.write(response, json, OpenApiException.misconfigured(
                    "服务端配置错误：该端点未声明所需 scope",
                    "这属于平台侧缺陷，请联系平台管理员（带 X-Request-Id）。调用方无法自行解决"));
            return false;
        }
        // NONE 必须在取 principal 之前判。
        if (required.value() == OpenApiScopeEnumVO.NONE) {
            return true;
        }
        OpenApiPrincipalVO principal = OpenApiContext.get();
        if (principal == null) {
            // 正常情况下过滤器已经拦过。
            OpenApiErrors.write(response, json, OpenApiException.unauthorized(
                    "缺少有效的 access_token",
                    "请在 Authorization 头带上 Bearer 令牌"));
            return false;
        }
        String scope = required.value().getCode();
        if (!principal.hasScope(scope)) {
            OpenApiErrors.writeMissingScope(response, json, scope);
            return false;
        }
        return true;
    }
}
