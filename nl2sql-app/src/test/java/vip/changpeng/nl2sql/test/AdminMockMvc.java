package vip.changpeng.nl2sql.test;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultHandler;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 给请求自动带上管理台会话的 MockMvc 包装。 */
public class AdminMockMvc {

    private static final String ADMIN_PREFIX = "/api/admin/";

    private static final String LOGIN_PATH = "/api/admin/auth/login";

    private final MockMvc delegate;

    /** 当前令牌；为 null 时表示"不带"（用于未登录用例） */
    private volatile String token;

    public AdminMockMvc(MockMvc delegate) {
        this.delegate = delegate;
    }

    /** 切换成另一个令牌（如租户管理员、无权限用户） */
    public void useToken(String token) {
        this.token = token;
    }

    /** 原始 MockMvc，用于验"未登录应 401"这类必须不带令牌的场景 */
    public MockMvc raw() {
        return delegate;
    }

    public org.springframework.test.web.servlet.ResultActions perform(RequestBuilder request)
            throws Exception {
        return delegate.perform(decorate(request));
    }

    private RequestBuilder decorate(RequestBuilder request) {
        if (!(request instanceof MockHttpServletRequestBuilder builder)) {
            return request;
        }
        String uri = uriOf(builder);
        if (uri == null || !uri.startsWith(ADMIN_PREFIX) || uri.startsWith(LOGIN_PATH)) {
            return request;
        }
        String current = token;
        if (current == null) {
            return request;
        }
        return builder.header("Authorization", "Bearer " + current);
    }

    /** 取 builder 上的路径。 */
    private String uriOf(MockHttpServletRequestBuilder builder) {
        try {
            return builder.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        } catch (RuntimeException e) {
            // 取不到路径就不加头：宁可让那条测试 401（它会失败，人会发现）， 也不要因为猜路径而给非管理台请求加上令牌
            return null;
        }
    }

    // 便于测试里继续链式调用 andExpect/andReturn 的透传（ResultActions 已返回，无需再包）
    public static ResultHandler nothing() {
        return result -> {
        };
    }

    public static ResultMatcher anyStatus() {
        return result -> {
        };
    }
}
