package vip.changpeng.nl2sql.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 向量化配置（nl2sql.embedding.*）。 */
@Data
@ConfigurationProperties(prefix = "nl2sql.embedding")
public class EmbeddingProperties {

    /** 提供方：auto / dashscope / hash。 */
    private String provider = "auto";

    /** DashScope API Key */
    private String apiKey;

    /** 兼容 OpenAI 协议的 base url */
    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";

    /** 向量模型 */
    private String model = "text-embedding-v3";

    /** 向量维度，必须与 schema_chunk.embedding 的列定义一致 */
    private int dimension = 1024;

    /** 单次请求条数上限。 */
    private int batchSize = 10;

    /** 是否在请求体里带 dimensions 字段（仅支持自定义维度的模型认这个字段） */
    private boolean sendDimensions = true;
}
