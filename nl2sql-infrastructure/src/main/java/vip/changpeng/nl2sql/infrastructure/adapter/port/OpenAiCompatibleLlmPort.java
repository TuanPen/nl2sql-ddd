package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRoleEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Consumer;

/** OpenAI 兼容协议的模型接入（DeepSeek / 通义千问 / 任何兼容网关）。 */
public class OpenAiCompatibleLlmPort implements ILlmPort {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleLlmPort.class);

    /** 非流式生成的整体超时：长 prompt + 长输出，太短会把正常请求掐断 */
    private static final Duration COMPLETE_TIMEOUT = Duration.ofSeconds(120);

    /** 流式整体超时给得更宽：首字之后还要逐块推完 */
    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(300);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private static final String DONE = "[DONE]";

    private final String baseUrl;

    private final String apiKey;

    private final String model;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    /** 是否在 system 段打前缀缓存标记，且在渠道不认识该字段时自动摘掉。 */
    private volatile boolean cacheControlActive;

    public OpenAiCompatibleLlmPort(String baseUrl, String apiKey, String model,
                                   ObjectMapper objectMapper) {
        this(baseUrl, apiKey, model, objectMapper, "off");
    }

    public OpenAiCompatibleLlmPort(String baseUrl, String apiKey, String model,
                                   ObjectMapper objectMapper, String cacheControl) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.objectMapper = objectMapper;
        this.cacheControlActive = !"off".equalsIgnoreCase(
                cacheControl == null ? "auto" : cacheControl.trim());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    @Override
    public LlmResponseVO complete(LlmRequestVO request) {
        long start = System.currentTimeMillis();
        ObjectNode body = payload(request, false);
        HttpRequest httpRequest = httpRequest(body, COMPLETE_TIMEOUT);
        try {
            HttpResponse<String> response = httpClient.send(httpRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (cacheControlActive && rejectedForCacheControl(response)) {
                // 换渠道最容易踩的一脚：字段不认识就整条 400。
                log.warn("渠道不接受 cache_control，已关闭前缀缓存标记并重试: {}",
                        abbreviate(response.body()));
                cacheControlActive = false;
                httpRequest = httpRequest(payload(request, false), COMPLETE_TIMEOUT);
                response = httpClient.send(httpRequest,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            }
            long elapsed = System.currentTimeMillis() - start;
            if (response.statusCode() != 200) {
                throw new IllegalStateException("模型调用失败 HTTP " + response.statusCode()
                        + ": " + abbreviate(response.body()));
            }
            return parseResult(response.body(), elapsed);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型调用被中断", e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException) {
                throw (IllegalStateException) e;
            }
            throw new IllegalStateException("模型调用异常: " + e.getMessage(), e);
        }
    }

    @Override
    public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
        long start = System.currentTimeMillis();
        ObjectNode body = payload(request, true);
        HttpRequest httpRequest = httpRequest(body, STREAM_TIMEOUT);
        StringBuilder collected = new StringBuilder();
        int promptTokens = 0;
        int completionTokens = 0;
        int cachedTokens = 0;
        try {
            HttpResponse<InputStream> response = httpClient.send(httpRequest,
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                String error = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
                throw new IllegalStateException("模型流式调用失败 HTTP " + response.statusCode()
                        + ": " + abbreviate(error));
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        // 空行是块分隔符，": keep-alive" 之类的注释行直接跳过
                        continue;
                    }
                    String data = line.substring("data:".length()).trim();
                    if (data.isEmpty()) {
                        continue;
                    }
                    if (DONE.equals(data)) {
                        break;
                    }
                    JsonNode node = readTree(data);
                    if (node == null) {
                        continue;
                    }
                    JsonNode usage = node.get("usage");
                    if (usage != null) {
                        promptTokens = usage.path("prompt_tokens").asInt(promptTokens);
                        completionTokens = usage.path("completion_tokens").asInt(completionTokens);
                        cachedTokens = usage.path("prompt_tokens_details")
                                .path("cached_tokens").asInt(cachedTokens);
                    }
                    String delta = node.path("choices").path(0).path("delta").path("content").asText("");
                    if (!delta.isEmpty()) {
                        collected.append(delta);
                        // 只回调增量：前端已经渲染出去的文字没法撤回，重复推送会变成重影
                        onChunk.accept(delta);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型流式调用被中断", e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException) {
                throw (IllegalStateException) e;
            }
            throw new IllegalStateException("模型流式调用异常: " + e.getMessage(), e);
        }
        long elapsed = System.currentTimeMillis() - start;
        log.debug("模型流式完成 model={} chars={} elapsed={}ms", model, collected.length(), elapsed);
        return LlmResponseVO.builder()
                .content(collected.toString())
                .model(model)
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .cachedTokens(cachedTokens)
                .origin(LlmOriginEnumVO.REAL)
                .elapsedMillis(elapsed)
                .truncated(false)
                .build();
    }

    @Override
    public String mode() {
        return "openai-compatible:" + model;
    }

    @Override
    public boolean realModel() {
        return true;
    }

    // 内部

    private ObjectNode payload(LlmRequestVO request, boolean stream) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", model);
        body.put("temperature", request.getTemperature());
        if (stream) {
            body.put("stream", true);
            // 不带这个时多数网关不会在流里返回 usage，token 统计就永远是 0
            body.putObject("stream_options").put("include_usage", true);
        }
        if (request.getMaxTokens() > 0) {
            body.put("max_tokens", request.getMaxTokens());
        }
        if (request.isJsonMode()) {
            // 服务端 JSON 模式：解码阶段就限定输出形态，模型不会吐 json 代码块
            body.putObject("response_format").put("type", "json_object");
        }
        ArrayNode messages = body.putArray("messages");
        // 只标第一个系统段：它就是"公共前缀"的边界，标在别处不会增加命中范围， 反而会让渠道在 user 段边界另起一个缓存点，白白多占额度
        boolean markNextSystem = cacheControlActive;
        for (LlmMessageVO message : request.getMessages()) {
            ObjectNode item = messages.addObject();
            item.put("role", message.getRole().getCode());
            if (markNextSystem && LlmRoleEnumVO.SYSTEM == message.getRole()) {
                ArrayNode parts = item.putArray("content");
                ObjectNode part = parts.addObject();
                part.put("type", "text");
                part.put("text", message.getContent());
                part.putObject("cache_control").put("type", "ephemeral");
                markNextSystem = false;
            } else {
                item.put("content", message.getContent());
            }
        }
        return body;
    }

    private HttpRequest httpRequest(ObjectNode body, Duration timeout) {
        try {
            return HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("构造模型请求失败: " + e.getMessage(), e);
        }
    }

    private LlmResponseVO parseResult(String raw, long elapsed) {
        JsonNode node = readTree(raw);
        if (node == null) {
            throw new IllegalStateException("模型返回无法解析: " + abbreviate(raw));
        }
        JsonNode choice = node.path("choices").path(0);
        String content = choice.path("message").path("content").asText("");
        JsonNode usage = node.get("usage");
        int promptTokens = usage == null ? 0 : usage.path("prompt_tokens").asInt(0);
        int completionTokens = usage == null ? 0 : usage.path("completion_tokens").asInt(0);
        // 命中缓存的部分单独计量：这是判断提示词分层是否生效的唯一依据。
        int cachedTokens = usage == null ? 0 : usage.path("prompt_tokens_details").path("cached_tokens").asInt(0);
        // finish_reason=length 表示被上限截断。
        boolean truncated = "length".equals(choice.path("finish_reason").asText(""));
        log.debug("模型调用完成 model={} promptTokens={} cachedTokens={} completionTokens={} elapsed={}ms truncated={}",
                model, promptTokens, cachedTokens, completionTokens, elapsed, truncated);
        return LlmResponseVO.builder()
                .content(content == null ? "" : content)
                .model(model)
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .cachedTokens(cachedTokens)
                .origin(LlmOriginEnumVO.REAL)
                .elapsedMillis(elapsed)
                .truncated(truncated)
                .build();
    }

    /** 渠道是否因为不认 cache_control 而拒绝（只认 400 + 报文提及）。 */
    private boolean rejectedForCacheControl(HttpResponse<String> response) {
        if (response.statusCode() != 400) {
            return false;
        }
        String body = response.body() == null ? "" : response.body().toLowerCase(Locale.ROOT);
        return body.contains("cache_control") || body.contains("cache control");
    }

    private JsonNode readTree(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (Exception e) {
            log.warn("模型响应解析失败: {}", abbreviate(raw));
            return null;
        }
    }

    private static String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ");
        return flat.length() <= 300 ? flat : flat.substring(0, 300) + "...";
    }
}
