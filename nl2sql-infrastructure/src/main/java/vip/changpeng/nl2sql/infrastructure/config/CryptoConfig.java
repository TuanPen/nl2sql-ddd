package vip.changpeng.nl2sql.infrastructure.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

/** 凭据加解密装配。 */
@Configuration
@EnableConfigurationProperties(SecretProperties.class)
public class CryptoConfig {

    @Bean
    public SecretBox secretBox(SecretProperties properties) {
        return new SecretBox(properties);
    }
}
