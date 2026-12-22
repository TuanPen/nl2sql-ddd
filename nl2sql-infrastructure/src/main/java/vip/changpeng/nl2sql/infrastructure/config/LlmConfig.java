package vip.changpeng.nl2sql.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.OfflineLlmPort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.OpenAiCompatibleLlmPort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.ScriptedLlmPort;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** 对话模型装配。 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    private static final String PLACEHOLDER = "not-configured";

    @Bean
    public ILlmPort llmPort(LlmProperties properties, ObjectMapper objectMapper) {
        String provider = properties.getProvider() == null
                ? "auto" : properties.getProvider().trim().toLowerCase(Locale.ROOT);

        if ("offline".equals(provider) || "mock".equals(provider)) {
            log.warn("LLM: 离线桩（provider={}），结构化请求一律拒答，不生成答案", provider);
            return new OfflineLlmPort();
        }

        if ("scripted".equals(provider)) {
            return new ScriptedLlmPort(readScriptedLines(properties.getScriptedPath()), objectMapper);
        }

        boolean keyReady = hasKey(properties.getApiKey());
        if ("openai".equals(provider) && !keyReady) {
            // 显式要求真实模型却拿到桩，等于答案全是假的而界面一切正常
            throw new IllegalStateException(
                    "nl2sql.llm.provider=openai 但未配置 nl2sql.llm.api-key"
                            + "（或环境变量 NL2SQL_LLM_APIKEY）。"
                            + "请补充 Key，或把 provider 改为 offline / auto。");
        }
        if (!keyReady) {
            log.warn("LLM: 未配置 api-key，使用离线桩。问答链路可跑通但不会生成查询与解读");
            return new OfflineLlmPort();
        }

        log.info("LLM: {} model={} baseUrl={} jsonMode={}", provider, properties.getModel(),
                properties.getBaseUrl(), properties.getJsonMode());
        return new OpenAiCompatibleLlmPort(properties.getBaseUrl(), properties.getApiKey(),
                properties.getModel(), objectMapper, properties.getCacheControl());
    }

    private boolean hasKey(String key) {
        String value = key == null ? "" : key.trim();
        return !value.isEmpty()
                && !PLACEHOLDER.equalsIgnoreCase(value)
                && !"sk-your-key".equalsIgnoreCase(value);
    }

    /** 读预置脚本，一行一条。 */
    private List<String> readScriptedLines(String location) {
        String path = location == null || location.isBlank()
                ? "classpath:scripted/ir-cases.jsonl" : location.trim();
        Resource resource = new DefaultResourceLoader().getResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException(
                    "nl2sql.llm.provider=scripted 但找不到预置脚本: " + path
                            + "（放到 nl2sql-app/src/main/resources/scripted/ 下，"
                            + "或用 nl2sql.llm.scripted-path 指定绝对路径）");
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        } catch (IOException e) {
            throw new IllegalStateException("读取预置脚本失败: " + path, e);
        }
    }
}
