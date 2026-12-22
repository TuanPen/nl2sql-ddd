package vip.changpeng.nl2sql.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 提示词配置（nl2sql.prompt.*）。 */
@Data
@ConfigurationProperties(prefix = "nl2sql.prompt")
public class PromptProperties {

    /** 布局：legacy / split，默认 legacy。 */
    private String layout = "legacy";
}
