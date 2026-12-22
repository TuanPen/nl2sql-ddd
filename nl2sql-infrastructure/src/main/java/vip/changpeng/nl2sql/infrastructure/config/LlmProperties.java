package vip.changpeng.nl2sql.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 对话模型配置（nl2sql.llm.*）。 */
@Data
@ConfigurationProperties(prefix = "nl2sql.llm")
public class LlmProperties {

    /** 提供方：auto / openai / offline / scripted。 */
    private String provider = "auto";

    /** 预置脚本路径，scripted 档使用；支持 classpath: 与 file: 前缀。 */
    private String scriptedPath = "classpath:scripted/ir-cases.jsonl";

    /** 对话模型 API Key（DeepSeek / 通义 / 任何 OpenAI 兼容网关） */
    private String apiKey;

    /** 兼容 OpenAI 协议的 base url，不含 /chat/completions */
    private String baseUrl = "https://api.deepseek.com/v1";

    /** 前缀缓存标记：auto / on / off。 */
    private String cacheControl = "auto";

    /** 模型名 */
    private String model = "deepseek-chat";

    /** 采样温度：0 表示确定性输出，同一问句必须得到同一时间区间 */
    private double temperature = 0.0D;

    /** 结构化输出：auto / on / off。 */
    private String jsonMode = "auto";
}
