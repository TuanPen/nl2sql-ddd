package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** DashScope 向量化（text-embedding-v3，兼容 OpenAI 协议）。 */
public class DashScopeEmbeddingPort implements IEmbeddingPort {

    private static final Logger log = LoggerFactory.getLogger(DashScopeEmbeddingPort.class);

    /** 单次请求超时：向量化是同步调用，超时太长会把整条问答拖死 */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** 各代模型的单次批量硬上限。 */
    private static final int MAX_BATCH_V3 = 10;

    private static final int MAX_BATCH_LEGACY = 25;

    private final String baseUrl;

    private final String apiKey;

    private final String model;

    private final int dimension;

    private final int batchSize;

    /** 是否把 dimensions 写进请求体：只有支持自定义维度的模型才认这个字段 */
    private final boolean sendDimensions;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    public DashScopeEmbeddingPort(String baseUrl, String apiKey, String model, int dimension,
                                  int batchSize, boolean sendDimensions, ObjectMapper objectMapper) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.dimension = dimension;
        this.batchSize = clampBatch(model, batchSize);
        this.sendDimensions = sendDimensions;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    }

    @Override
    public float[] embed(String text) {
        return embedAll(List.of(text)).get(0);
    }

    /** 按模型名夹批，超了打 WARN 后按上限执行。 */
    private static int clampBatch(String model, int configured) {
        String name = model == null ? "" : model.toLowerCase(Locale.ROOT);
        int cap = name.contains("v3") ? MAX_BATCH_V3 : MAX_BATCH_LEGACY;
        int value = Math.max(1, configured);
        if (value > cap) {
            log.warn("向量化 batchSize={} 超过模型 {} 的单批上限 {}，按上限执行", value, model, cap);
            return cap;
        }
        return value;
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        if (texts.isEmpty()) {
            return List.of();
        }
        List<float[]> out = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += batchSize) {
            List<String> batch = texts.subList(start, Math.min(texts.size(), start + batchSize));
            out.addAll(requestBatch(batch));
        }
        return out;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public String mode() {
        return "dashscope:" + model;
    }

    @Override
    public boolean realModel() {
        return true;
    }

    /** 单批请求。 */
    private List<float[]> requestBatch(List<String> batch) {
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", model);
            ArrayNode input = body.putArray("input");
            batch.forEach(input::add);
            if (sendDimensions) {
                body.put("dimensions", dimension);
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/embeddings"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body),
                            StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " - " + snippet(response.body()));
            }

            JsonNode data = objectMapper.readTree(response.body()).path("data");
            if (!data.isArray() || data.size() != batch.size()) {
                throw new IllegalStateException("返回条数不符: 期望 " + batch.size() + " 实际 " + data.size());
            }

            float[][] ordered = new float[batch.size()][];
            for (int i = 0; i < data.size(); i++) {
                JsonNode item = data.get(i);
                int index = item.path("index").asInt(i);
                if (index < 0 || index >= batch.size()) {
                    index = i;
                }
                JsonNode node = item.path("embedding");
                float[] vector = new float[node.size()];
                for (int j = 0; j < vector.length; j++) {
                    vector[j] = (float) node.get(j).asDouble();
                }
                if (vector.length != dimension) {
                    throw new IllegalStateException("维度不符: 期望 " + dimension + " 实际 " + vector.length
                            + "（schema_chunk.embedding 是 vector(" + dimension + ")，改维度必须同时改 DDL）");
                }
                ordered[index] = vector;
            }

            List<float[]> out = new ArrayList<>(batch.size());
            for (float[] vector : ordered) {
                if (vector == null) {
                    throw new IllegalStateException("返回结果缺少向量");
                }
                out.add(vector);
            }
            return out;
        } catch (InterruptedException e) {
            // 保留中断标记：吞掉中断会让上层线程池无法正确退出
            Thread.currentThread().interrupt();
            throw new IllegalStateException("向量化被中断", e);
        } catch (Exception e) {
            log.warn("DashScope 向量化失败（{} 条）: {}", batch.size(), e.getMessage());
            throw new IllegalStateException("向量化失败: " + e.getMessage(), e);
        }
    }

    private String snippet(String body) {
        if (body == null) {
            return "";
        }
        return body.substring(0, Math.min(200, body.length()));
    }

    private String trimTrailingSlash(String value) {
        String result = value == null ? "" : value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
