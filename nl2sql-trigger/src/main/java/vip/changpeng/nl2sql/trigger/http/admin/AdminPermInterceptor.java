package vip.changpeng.nl2sql.trigger.http.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.io.IOException;
import java.util.Map;

/** 按方法上的 RequirePerm 校验权限点。 */
@Slf4j
@Component
public class AdminPermInterceptor implements HandlerInterceptor {

    private final ObjectMapper json;

    public AdminPermInterceptor(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }
        // CORS 预检不带 Authorization，过滤器已放行；这里也必须放行
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!(handler instanceof HandlerMethod method)) {
            // 静态资源、错误页转发等。
            return true;
        }
        RequirePerm required = method.getMethodAnnotation(RequirePerm.class);
        if (required == null) {
            write(response, 500, "服务端配置错误：该端点未声明所需权限点",
                    "这属于平台侧缺陷，请联系管理员（带 X-Request-Id）。调用方无法自行解决",
                    "MISCONFIGURED");
            return false;
        }
        // NONE 必须在取 principal 之前判：登录端点没有会话（它本身就在建立会话）
        if (AdminPerms.NONE.equals(required.value())) {
            return true;
        }
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            // 正常情况下过滤器已经拦过。
            log.warn("拦截器未拿到登录身份，路径={}", request.getRequestURI());
            write(response, 401, "缺少登录凭证", "请先登录，并在 Authorization 头带 Bearer token",
                    "UNAUTHORIZED");
            return false;
        }
        String perm = required.value();
        if (!user.hasPermission(perm)) {
            // error 里要带上缺的是哪个：只说"权限不足"，用户只能来问自己少了什么， 而我们这边的回答也是去翻库里那一行
            write(response, 403, "缺少权限：" + perm,
                    "该操作需要权限点 " + perm + "。请联系管理员为你的角色勾选对应菜单权限",
                    "FORBIDDEN");
            log.info("管理台权限不足: user={} 缺={}", user.getUserName(), perm);
            return false;
        }
        return true;
    }

    /** 写错误响应。 */
    private void write(HttpServletResponse response, int status, String error,
                       String hint, String stage) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getWriter(),
                Map.of("error", error, "hint", hint, "stage", stage));
        response.getWriter().flush();
    }
}
