package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import vip.changpeng.nl2sql.trigger.http.ask.AskStreamProperties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** 流式问答的两个可调参数真的绑上了。 */
@SpringBootTest
class AskStreamConfigTest {

    private static final String KEY_TIMEOUT = "nl2sql.ask.stream.timeout-millis";

    private static final String KEY_EXPOSE_SQL = "nl2sql.ask.stream.expose-sql";

    @Autowired
    private AskStreamProperties properties;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("timeout-millis / expose-sql 从 yml 绑到 Properties")
    void streamKnobsAreBoundFromYml() {
        assertEquals(Long.parseLong(environment.getRequiredProperty(KEY_TIMEOUT)),
                properties.getTimeoutMillis(), "超时值没绑上：@ConfigurationProperties 前缀或字段名不对");
        assertEquals(Boolean.parseBoolean(environment.getProperty(KEY_EXPOSE_SQL, "false")),
                properties.isExposeSql(), "expose-sql 没绑上：默认 false 会让人以为『已经关好了』");
        assertNotNull(properties, "AskStreamProperties 没被注册成 bean");
    }
}
