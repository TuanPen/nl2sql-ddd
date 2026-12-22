package vip.changpeng.nl2sql.test;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort;

/** 给问答面（/api/ask）请求自动带登录态的 MockMvc 包装。 */
public class AskMockMvc {

    private static final String ASK_PREFIX = "/api/ask";

    private static final String STREAM_SUFFIX = "/stream";

    private final MockMvc delegate;

    private final ISseTicketPort ticketPort;

    /** 当前会话令牌；null 表示未登录（用于验 401） */
    private String token;

    private Long userId;

    private Long tenantId;

    public AskMockMvc(MockMvc delegate, ISseTicketPort ticketPort) {
        this.delegate = delegate;
        this.ticketPort = ticketPort;
    }

    /** 设定当前身份。 */
    public AskMockMvc actAs(String token, Long userId, Long tenantId) {
        this.token = token;
        this.userId = userId;
        this.tenantId = tenantId;
        return this;
    }

    /** 原始 MockMvc，用于验"未登录应 401" */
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
        if (uri == null || !uri.startsWith(ASK_PREFIX) || token == null) {
            return request;
        }
        if (uri.endsWith(STREAM_SUFFIX)) {
            // 每次请求现签一张：票是一次性的，复用第二张一定失败
            return builder.param("ticket", ticketPort.issue(userId, tenantId));
        }
        return builder.header("Authorization", "Bearer " + token);
    }

    /** 取 builder 上的路径。 */
    private String uriOf(MockHttpServletRequestBuilder builder) {
        try {
            return builder.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        } catch (RuntimeException e) {
            // 取不到路径就不加凭证：让那条测试 401 失败，人会看到； 不猜路径去加，避免给非问答请求塞凭证
            return null;
        }
    }
}
