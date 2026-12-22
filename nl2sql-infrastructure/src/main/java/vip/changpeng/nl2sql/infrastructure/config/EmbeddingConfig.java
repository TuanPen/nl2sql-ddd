package vip.changpeng.nl2sql.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.DashScopeEmbeddingPort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.HashEmbeddingPort;

import java.util.Locale;

/** 向量化装配。 */
@Configuration
@EnableConfigurationProperties(EmbeddingProperties.class)
public class EmbeddingConfig {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingConfig.class);

    private static final String PLACEHOLDER = "not-configured";

    @Bean
    public IEmbeddingPort embeddingPort(EmbeddingProperties properties, ObjectMapper objectMapper) {
        String provider = properties.getProvider() == null
                ? "auto" : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        boolean keyReady = hasKey(properties.getApiKey());

        if ("hash".equals(provider)) {
            log.warn("Embedding: 哈希模式（显式配置 provider=hash），无语义泛化能力，仅供开发与测试");
            return new HashEmbeddingPort(properties.getDimension());
        }
        if ("dashscope".equals(provider)) {
            if (!keyReady) {
                // 启动即失败，不静默降级：真实模式要求下用哈希向量建索引， 之后换成真实 Key 重建索引前，召回全是噪声且不报错
                throw new IllegalStateException(
                        "nl2sql.embedding.provider=dashscope 但未配置 nl2sql.embedding.api-key"
                                + "（或环境变量 DASHSCOPE_API_KEY）。"
                                + "请补充 Key，或把 provider 改为 hash / auto。");
            }
            log.info("Embedding: {} model={} dim={}", "dashscope", properties.getModel(),
                    properties.getDimension());
            return dashscopePort(properties, objectMapper);
        }

        if (keyReady) {
            log.info("Embedding: auto 选中 dashscope，model={} dim={}", properties.getModel(),
                    properties.getDimension());
            return dashscopePort(properties, objectMapper);
        }
        log.warn("Embedding: auto 未找到 Key，使用哈希向量（dim={}）。"
                + "索引模式会记为 {}，换成真实模型后需重建索引", properties.getDimension(),
                HashEmbeddingPort.MODE);
        return new HashEmbeddingPort(properties.getDimension());
    }

    private IEmbeddingPort dashscopePort(EmbeddingProperties properties, ObjectMapper objectMapper) {
        return new DashScopeEmbeddingPort(properties.getBaseUrl(), properties.getApiKey(),
                properties.getModel(), properties.getDimension(), properties.getBatchSize(),
                properties.isSendDimensions(), objectMapper);
    }

    private boolean hasKey(String key) {
        String value = key == null ? "" : key.trim();
        return !value.isEmpty()
                && !PLACEHOLDER.equalsIgnoreCase(value)
                && !"sk-your-key".equalsIgnoreCase(value);
    }
}
