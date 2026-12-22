package vip.changpeng.nl2sql.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IFreeformParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.JacksonFreeformParsePort;
import vip.changpeng.nl2sql.infrastructure.adapter.port.JacksonIrParsePort;

/** 解析器装配。 */
@Configuration
public class ParserConfig {

    @Bean
    public IIrParsePort irParsePort(ObjectMapper objectMapper) {
        return new JacksonIrParsePort(objectMapper);
    }

    @Bean
    public IFreeformParsePort freeformParsePort(ObjectMapper objectMapper) {
        return new JacksonFreeformParsePort(objectMapper);
    }
}
