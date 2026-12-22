package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.trigger.http.openapi.OpenApiScopeInterceptor;
import vip.changpeng.nl2sql.trigger.http.openapi.RequireScope;

import jakarta.servlet.DispatcherType;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** scope 词表与拦截器的纯单测。 */
class OpenApiScopeTest {

    private final ObjectMapper json = new ObjectMapper();

    private final OpenApiScopeInterceptor interceptor = new OpenApiScopeInterceptor(json);

    @AfterEach
    void clearContext() {
        OpenApiContext.clear();
    }

    // 词表

    @Test
    void parseDeduplicatesAndJoinKeepsVocabularyOrder() {
        Set<String> parsed = OpenApiScopeEnumVO.parse("  ask:stream   ask:query  ask:stream  ");
        assertEquals(2, parsed.size(), "重复词要去掉，否则 token 响应里的 scope 会多一个词");

        // 输入顺序是 stream,query；join 必须按词表顺序回 query,stream
        assertEquals("ask:query ask:stream", OpenApiScopeEnumVO.join(parsed));
    }

    @Test
    void unknownScopeIsKeptNotDropped() {
        Set<String> parsed = OpenApiScopeEnumVO.parse("ask:query future:scope");
        assertEquals("ask:query future:scope", OpenApiScopeEnumVO.join(parsed),
                "悄悄丢掉未知词会让『申请了但 token 里没有』变成查不出原因的现象");
        assertEquals(1, OpenApiScopeEnumVO.unknown("ask:query future:scope").size());
    }

    @Test
    void ofNeverReturnsNone() {
        assertEquals(OpenApiScopeEnumVO.ASK_QUERY, OpenApiScopeEnumVO.of("ASK:QUERY"));
        assertNull(OpenApiScopeEnumVO.of("ask:qury"), "拼错必须返回 null，不能兜成 NONE");
        assertNull(OpenApiScopeEnumVO.of(""));
    }

    @Test
    void principalNoneAlwaysPasses() {
        OpenApiPrincipalVO p = OpenApiPrincipalVO.builder()
                .appId(1L).tenantId(0L).datasetCode("d")
                .scopes(Set.of()).build();
        assertTrue(p.hasScope(""), "NONE 的语义是『这个端点不需要权限』，不是『需要空权限』");
        assertFalse(p.hasScope("ask:query"));
    }

    // 拦截器

    @Test
    void nonePassesEvenWithoutPrincipal() throws Exception {
        // /oauth/ 走 client_id+secret，过滤器不会写 Context。
        assertTrue(interceptor.preHandle(request(DispatcherType.REQUEST, "GET"), response(),
                handler("none")));
    }

    @Test
    void missingAnnotationIsRejectedAs500() throws Exception {
        MockHttpServletResponse response = response();
        boolean passed = interceptor.preHandle(request(DispatcherType.REQUEST, "GET"), response,
                handler("unannotated"));
        assertFalse(passed);
        assertEquals(500, response.getStatus());
        assertEquals("MISCONFIGURED", body(response).get("stage").asText());
        assertNotNull(body(response).get("hint"));
    }

    @Test
    void missingScopeIs403AndNamesTheMissingOne() throws Exception {
        OpenApiContext.set(OpenApiPrincipalVO.builder()
                .appId(1L).tenantId(0L).datasetCode("d")
                .scopes(Set.of("ask:stream")).build());
        MockHttpServletResponse response = response();
        boolean passed = interceptor.preHandle(request(DispatcherType.REQUEST, "GET"), response,
                handler("ask"));
        assertFalse(passed);
        assertEquals(403, response.getStatus());
        JsonNode body = body(response);
        assertEquals("FORBIDDEN", body.get("stage").asText());
        assertTrue(body.get("error").asText().contains("ask:query"),
                "只说『权限不足』，对接方只能来问自己少了什么");
    }

    @Test
    void asyncDispatchIsSkippedOrSseTailGetsA401Json() throws Exception {
        // SSE 完成时容器再走一遍 DispatcherServlet，那时 Context 已清空。
        assertTrue(interceptor.preHandle(request(DispatcherType.ASYNC, "GET"), response(),
                handler("ask")));
    }

    @Test
    void optionsPreflightIsSkipped() throws Exception {
        assertTrue(interceptor.preHandle(request(DispatcherType.REQUEST, "OPTIONS"), response(),
                handler("ask")));
    }

    // 辅助

    private JsonNode body(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }

    private MockHttpServletRequest request(DispatcherType type, String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/openapi/v1/ping");
        request.setDispatcherType(type);
        return request;
    }

    private MockHttpServletResponse response() {
        return new MockHttpServletResponse();
    }

    private HandlerMethod handler(String name) throws Exception {
        Probe probe = new Probe();
        return new HandlerMethod(probe, Probe.class.getMethod(name));
    }

    /** 只用于给 HandlerMethod 提供带注解的方法，不是生产端点 */
    public static class Probe {

        @RequireScope(OpenApiScopeEnumVO.NONE)
        public void none() {
        }

        public void unannotated() {
        }

        @RequireScope(OpenApiScopeEnumVO.ASK_QUERY)
        public void ask() {
        }
    }
}
