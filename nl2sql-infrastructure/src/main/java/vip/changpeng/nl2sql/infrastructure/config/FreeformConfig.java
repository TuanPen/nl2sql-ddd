package vip.changpeng.nl2sql.infrastructure.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformPolicyVO;

/** 通道 B 装配。 */
@Configuration
@EnableConfigurationProperties(FreeformProperties.class)
public class FreeformConfig {

    @Bean
    public FreeformPolicyVO freeformPolicy(FreeformProperties properties) {
        return FreeformPolicyVO.builder()
                .enabled(properties.isEnabled())
                .maxRounds(properties.getMaxRounds())
                .maxClarifyRounds(properties.getMaxClarifyRounds())
                .maxColumns(properties.getMaxColumns())
                .build();
    }
}
