package vip.changpeng.nl2sql.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 连接凭据的主密钥配置（nl2sql.secret.*）。 */
@Data
@ConfigurationProperties(prefix = "nl2sql.secret")
public class SecretProperties {

    /** base64 编码的 16 或 32 字节密钥；对应环境变量 NL2SQL_SECRET_KEY */
    private String key;
}
