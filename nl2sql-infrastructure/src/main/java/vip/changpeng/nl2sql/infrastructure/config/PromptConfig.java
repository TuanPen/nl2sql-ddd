package vip.changpeng.nl2sql.infrastructure.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;

/** 提示词装配。 */
@Configuration
@EnableConfigurationProperties(PromptProperties.class)
public class PromptConfig {

    @Bean
    public IrPromptStrategy irPromptStrategy(PromptProperties properties) {
        return new IrPromptStrategy(PromptLayoutEnumVO.of(properties.getLayout()));
    }
}
