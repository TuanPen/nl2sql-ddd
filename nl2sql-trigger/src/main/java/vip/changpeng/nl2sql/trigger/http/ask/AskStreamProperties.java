package vip.changpeng.nl2sql.trigger.http.ask;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 流式问答的可调参数。 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "nl2sql.ask.stream")
public class AskStreamProperties {

    /** SSE 连接最长存活时间（毫秒）。 */
    private long timeoutMillis = 60_000L;

    /** 是否把 SQL 推给前端。 */
    private boolean exposeSql = false;
}
