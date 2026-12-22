package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IConnectionProbePort;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.ConnectionProbeVO;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.util.Properties;
import java.util.regex.Pattern;

/** 用一次性连接试连，不碰连接池缓存。 */
@Component
public class JdbcConnectionProbeAdapter implements IConnectionProbePort {

    private static final Logger log = LoggerFactory.getLogger(JdbcConnectionProbeAdapter.class);

    /** 错误消息里出现 password/secret 之后的内容一律抹掉，连等号一起 */
    private static final Pattern SECRET_IN_TEXT =
            Pattern.compile("(?i)(password|passwd|pwd|secret)\\s*=\\s*[^\\s,;&\\]\\}]+");

    /** 错误消息里常整段带回连接串，查询串里的网络参数等于内部拓扑 */
    private static final Pattern URL_IN_TEXT =
            Pattern.compile("(jdbc:[a-zA-Z0-9]+://[^\\s,;\\]\\})]+)\\?[^\\s,;\\]\\}]+");

    private final SecretBox secretBox;

    public JdbcConnectionProbeAdapter(SecretBox secretBox) {
        this.secretBox = secretBox;
    }

    @Override
    public ConnectionProbeVO probeStored(DatasourceEntity datasource, int timeoutSeconds) {
        if (datasource == null) {
            return ConnectionProbeVO.failure(0L, "数据源不存在");
        }
        String plain;
        try {
            plain = secretBox.decrypt(datasource.getPasswordEnc());
        } catch (RuntimeException e) {
            // 主密钥轮换后老密文解不开是真实会发生的事，必须给出与"密码错"不同的提示， 否则运维会去改密码，而问题在主密钥
            return ConnectionProbeVO.failure(0L, "密文解密失败（主密钥可能已轮换）: "
                    + sanitize(e.getMessage(), e.getClass().getSimpleName()));
        }
        return probe(datasource.getJdbcUrl(), datasource.getUsername(), plain, timeoutSeconds);
    }

    @Override
    public ConnectionProbeVO probe(String jdbcUrl, String username, String password, int timeoutSeconds) {
        long started = System.currentTimeMillis();
        Properties props = new Properties();
        props.setProperty("user", username == null ? "" : username);
        props.setProperty("password", password == null ? "" : password);
        applyTimeout(props, jdbcUrl, timeoutSeconds);
        try (Connection connection = DriverManager.getConnection(jdbcUrl, props)) {
            DatabaseMetaData meta = connection.getMetaData();
            String product = meta.getDatabaseProductName() + " " + meta.getDatabaseProductVersion();
            String driver = meta.getDriverName() + " " + meta.getDriverVersion();
            long elapsed = System.currentTimeMillis() - started;
            log.info("试连成功: url={} 耗时={}ms 产品={}", safeUrl(jdbcUrl), elapsed, product);
            return ConnectionProbeVO.success(elapsed, product, driver);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - started;
            String message = sanitize(e.getMessage(), e.getClass().getSimpleName());
            // 只记脱敏后的摘要：工单和技术支持都从这行日志往外贴
            log.warn("试连失败: url={} 耗时={}ms 原因={}", safeUrl(jdbcUrl), elapsed, message);
            return ConnectionProbeVO.failure(elapsed, message);
        }
    }

    /** 按方言给 connectTimeout 定单位。 */
    private void applyTimeout(Properties props, String jdbcUrl, int timeoutSeconds) {
        String url = jdbcUrl == null ? "" : jdbcUrl.toLowerCase();
        if (url.startsWith("jdbc:postgresql:")) {
            props.setProperty("connectTimeout", String.valueOf(timeoutSeconds));
            props.setProperty("socketTimeout", String.valueOf(timeoutSeconds));
        } else if (url.startsWith("jdbc:mysql:")) {
            props.setProperty("connectTimeout", String.valueOf(timeoutSeconds * 1000L));
            props.setProperty("socketTimeout", String.valueOf(timeoutSeconds * 1000L));
        }
    }

    private String sanitize(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String text = URL_IN_TEXT.matcher(raw).replaceAll("$1?<已省略>");
        text = SECRET_IN_TEXT.matcher(text).replaceAll("$1=<已省略>");
        // 驱动偶尔会把整坨堆栈塞进 message；截断到一行，避免把日志和接口都撑爆
        text = text.replace('\n', ' ').replace('\r', ' ');
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    private String safeUrl(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "-";
        }
        int mark = jdbcUrl.indexOf('?');
        return mark < 0 ? jdbcUrl : jdbcUrl.substring(0, mark);
    }
}
