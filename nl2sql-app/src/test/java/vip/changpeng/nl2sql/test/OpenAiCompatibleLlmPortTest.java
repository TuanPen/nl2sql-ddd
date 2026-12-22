package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.infrastructure.adapter.port.OpenAiCompatibleLlmPort;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** OpenAI 兼容协议适配测试。 */
class OpenAiCompatibleLlmPortTest {

    private HttpServer server;

    private final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 由用例设定的假响应：状态码 + 正文 + 是否按 SSE 逐块 flush */
    private int status;

    private String responseBody;

    private boolean chunked;

    /** 模拟"渠道不认识 cache_control"：第一次带该字段就 400 */
    private boolean rejectCacheControlOnce;

    private final java.util.concurrent.atomic.AtomicInteger hits =
            new java.util.concurrent.atomic.AtomicInteger();

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8);
            lastRequestBody.set(requestBody);
            int hit = hits.incrementAndGet();
            if (rejectCacheControlOnce && hit == 1 && requestBody.contains("cache_control")) {
                byte[] error = ("{\"error\":{\"message\":\"Unsupported field: cache_control\"}}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(400, error.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(error);
                }
                return;
            }
            exchange.getResponseHeaders().add("Content-Type", chunked
                    ? "text/event-stream" : "application/json");
            exchange.sendResponseHeaders(status, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                if (chunked) {
                    for (String line : responseBody.split("\n")) {
                        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                } else {
                    out.write(responseBody.getBytes(StandardCharsets.UTF_8));
                }
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private OpenAiCompatibleLlmPort port() {
        return new OpenAiCompatibleLlmPort(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", "test-key",
                "qwen-plus", objectMapper);
    }

    private LlmRequestVO request(boolean json) {
        List<LlmMessageVO> messages = List.of(LlmMessageVO.system("sys"), LlmMessageVO.user("问题"));
        return json ? LlmRequestVO.json(messages) : LlmRequestVO.text(messages);
    }

    @Test
    @DisplayName("非流式：正文、token、finish_reason=length 三项都要正确落地")
    void completeParsesContentAndUsage() {
        status = 200;
        chunked = false;
        responseBody = """
                {"model":"qwen-plus","choices":[{"message":{"role":"assistant","content":"{\\"a\\":1}"},
                "index":0,"finish_reason":"length"}],
                "usage":{"prompt_tokens":19,"completion_tokens":5}}
                """;

        LlmResponseVO response = port().complete(request(true));

        assertEquals("{\"a\":1}", response.getContent());
        assertEquals(19, response.getPromptTokens());
        assertEquals(5, response.getCompletionTokens());
        // 截断必须显式暴露：截断的 JSON 一定解析失败，当成"模型输出不合法"去重试会连烧三次 token
        assertTrue(response.isTruncated());
        assertFalse(response.getContent().isBlank());
    }

    @Test
    @DisplayName("jsonMode 要写进请求体：这是服务端约束，不是 prompt 里的一句请求")
    void jsonModeAppearsInPayload() throws Exception {
        status = 200;
        chunked = false;
        responseBody = "{\"choices\":[{\"message\":{\"content\":\"{}\"},\"finish_reason\":\"stop\"}]}";

        port().complete(request(true));

        String body = lastRequestBody.get();
        assertTrue(body.contains("\"response_format\""), body);
        assertTrue(body.contains("json_object"), body);
        assertTrue(body.contains("\"temperature\":0.0"), "温度必须是 0，同一问句要得到同一结果");
    }

    @Test
    @DisplayName("流式：逐块回调、忽略注释行与 [DONE]、聚合结果与回调内容一致")
    void streamCollectsEveryChunkOnce() {
        status = 200;
        chunked = true;
        responseBody = """
                : keep-alive
                data: {"choices":[{"delta":{"content":"2026"}}]}
                data: {"choices":[{"delta":{"content":"年2月"}}]}
                data: {"choices":[{"delta":{}}], "usage":{"prompt_tokens":30,"completion_tokens":8,"prompt_tokens_details":{"cached_tokens":24}}}
                data: [DONE]
                """;

        List<String> chunks = new ArrayList<>();
        LlmResponseVO response = port().stream(request(false), chunks::add);

        assertEquals(List.of("2026", "年2月"), chunks, "每一块只能回调一次，且注释行不能当数据");
        assertEquals("2026年2月", response.getContent());
        assertEquals(30, response.getPromptTokens());
        assertEquals(8, response.getCompletionTokens());
        // 流式的 usage 常出现在最后一个 chunk，缓存命中也要在那里累计，否则流式永远统计为 0
        assertEquals(24, response.getCachedTokens());
        assertEquals(LlmOriginEnumVO.REAL, response.getOrigin());
    }

    @Test
    @DisplayName("缓存命中 token 单独解析：这是判断提示词分层有没有生效的唯一依据")
    void parsesCachedTokens() {
        status = 200;
        chunked = false;
        responseBody = """
                {"model":"qwen-plus","choices":[{"message":{"content":"{}"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":1304,"completion_tokens":71,
                          "prompt_tokens_details":{"cached_tokens":1152}}}
                """;

        LlmResponseVO response = port().complete(request(false));

        assertEquals(1152, response.getCachedTokens());
        assertEquals(LlmOriginEnumVO.REAL, response.getOrigin(), "真实端口必须显式标 REAL");
        assertTrue(response.cachedRatio() > 0.87, "命中率 " + response.cachedRatio());
    }

    @Test
    @DisplayName("网关不返回 cached_tokens 时按 0 处理，不能让整次调用失败")
    void missingCachedTokensIsZero() {
        status = 200;
        chunked = false;
        responseBody = """
                {"choices":[{"message":{"content":"{}"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":2}}
                """;

        LlmResponseVO response = port().complete(request(false));

        assertEquals(0, response.getCachedTokens());
        assertEquals(0.0D, response.cachedRatio());
    }

    @Test
    @DisplayName("非 200 直接抛：返回空正文会被上层当成「模型说答不了」，把网络故障说成能力问题")
    void nonOkStatusThrows() {
        status = 401;
        chunked = false;
        responseBody = "{\"error\":{\"message\":\"invalid api key\"}}";

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> port().complete(request(false)));
        assertTrue(error.getMessage().contains("401"), error.getMessage());
        assertTrue(error.getMessage().contains("invalid api key"), "错误详情要带出来才能排查");
    }

    @Test
    @DisplayName("开启标记时只标第一个系统段：它是公共前缀的边界")
    void marksSystemBlockOnly() {
        status = 200;
        chunked = false;
        responseBody = "{\"choices\":[{\"message\":{\"content\":\"{}\"},\"finish_reason\":\"stop\"}]}";

        new OpenAiCompatibleLlmPort("http://127.0.0.1:" + server.getAddress().getPort(),
                "k", "qwen-plus", objectMapper, "on").complete(request(false));

        String body = lastRequestBody.get();
        assertTrue(body.contains("cache_control"), body);
        assertEquals(1, body.split("cache_control", -1).length - 1,
                "只该出现一次，标在多个段上不会扩大命中范围");
    }

    @Test
    @DisplayName("渠道不认 cache_control 时自动摘掉重试一次，换渠道不该让业务代码跟着改")
    void degradesWhenChannelRejectsCacheControl() {
        status = 200;
        chunked = false;
        responseBody = "{\"choices\":[{\"message\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}";
        rejectCacheControlOnce = true;

        OpenAiCompatibleLlmPort port = new OpenAiCompatibleLlmPort(
                "http://127.0.0.1:" + server.getAddress().getPort(), "k", "qwen-plus",
                objectMapper, "on");
        LlmResponseVO response = port.complete(request(false));

        assertEquals("ok", response.getContent());
        assertEquals(2, hits.get(), "第一次被拒，应当摘掉字段重试一次");
        assertFalse(lastRequestBody.get().contains("cache_control"), "重试请求不能再带该字段");
    }

    @Test
    @DisplayName("mode 带模型名，用于 debug 与缓存分桶")
    void modeCarriesModelName() {
        assertEquals("openai-compatible:qwen-plus", port().mode());
        assertTrue(port().realModel());
    }
}
