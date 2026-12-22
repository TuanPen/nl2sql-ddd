package vip.changpeng.nl2sql.infrastructure.gateway;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

import javax.sql.DataSource;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 业务库连接池注册表：按数据源缓存只读连接池。 */
@Component
public class JdbcDataSourceRegistry {

    private static final Logger log = LoggerFactory.getLogger(JdbcDataSourceRegistry.class);

    /** Hikari 对这两个值有下限要求，配置小于下限会直接抛，这里先夹住 */
    private static final long MIN_IDLE_TIMEOUT_MILLIS = 10_000L;

    private static final long MIN_MAX_LIFETIME_MILLIS = 30_000L;

    private static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";

    private static final String POSTGRESQL_DRIVER = "org.postgresql.Driver";

    private final SecretBox secretBox;

    /** key = id:revision，value = 该版本的池 */
    private final Map<String, HikariDataSource> pools = new ConcurrentHashMap<>();

    public JdbcDataSourceRegistry(SecretBox secretBox) {
        this.secretBox = secretBox;
    }

    public DataSource dataSourceOf(DatasourceEntity datasource) {
        if (datasource == null || datasource.getId() == null) {
            throw new IllegalArgumentException("数据源为空或没有 id，无法建立连接");
        }
        String key = cacheKey(datasource);
        HikariDataSource cached = pools.get(key);
        if (cached != null && !cached.isClosed()) {
            return cached;
        }
        synchronized (this) {
            cached = pools.get(key);
            if (cached != null && !cached.isClosed()) {
                return cached;
            }
            evictStale(datasource.getId(), key);
            HikariDataSource created = create(datasource, key);
            pools.put(key, created);
            return created;
        }
    }

    /** 供测试与运维确认"现在有几个池、连的是哪几个库" */
    public int poolCount() {
        return pools.size();
    }

    /** 池水位快照（平台看板「连接池占用」的数据源）。 */
    public java.util.List<PoolStat> snapshot() {
        Map<Long, PoolStat> latest = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, HikariDataSource> entry : pools.entrySet()) {
            HikariDataSource ds = entry.getValue();
            if (ds == null || ds.isClosed()) {
                continue;
            }
            Long datasourceId = datasourceIdOf(entry.getKey());
            if (datasourceId == null) {
                continue;
            }
            long revision = revisionOf(entry.getKey());
            PoolStat exists = latest.get(datasourceId);
            if (exists != null && exists.revision >= revision) {
                continue;
            }
            com.zaxxer.hikari.HikariPoolMXBean mx = null;
            try {
                mx = ds.getHikariPoolMXBean();
            } catch (RuntimeException e) {
                // 池刚建/刚关的瞬间拿不到 MXBean，按 0 处理即可，不让看板失败
                log.debug("读连接池 MXBean 失败: {}", e.getMessage());
            }
            latest.put(datasourceId, new PoolStat(
                    datasourceId, codeOf(ds.getPoolName()), revision,
                    mx == null ? 0 : mx.getActiveConnections(),
                    mx == null ? 0 : mx.getIdleConnections(),
                    mx == null ? 0 : mx.getTotalConnections(),
                    ds.getMaximumPoolSize(),
                    mx == null ? 0 : mx.getThreadsAwaitingConnection()));
        }
        return new java.util.ArrayList<>(latest.values());
    }

    /** 池键 id:revision 的 id 部分。 */
    private Long datasourceIdOf(String key) {
        int mark = key == null ? -1 : key.indexOf(':');
        if (mark <= 0) {
            return null;
        }
        try {
            return Long.parseLong(key.substring(0, mark));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private long revisionOf(String key) {
        int mark = key == null ? -1 : key.indexOf(':');
        if (mark < 0 || mark == key.length() - 1) {
            return 0L;
        }
        try {
            return Long.parseLong(key.substring(mark + 1));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 从池名里取数据源代码：{@code nl2sql-{code}-{id}-{revision}}。 */
    private String codeOf(String poolName) {
        if (poolName == null || !poolName.startsWith("nl2sql-")) {
            return poolName == null ? "-" : poolName;
        }
        String rest = poolName.substring("nl2sql-".length());
        int lastDash = rest.lastIndexOf('-');
        if (lastDash <= 0) {
            return rest;
        }
        String withoutRevision = rest.substring(0, lastDash);
        int prevDash = withoutRevision.lastIndexOf('-');
        return prevDash <= 0 ? withoutRevision : withoutRevision.substring(0, prevDash);
    }

    /** 一个池的瞬时水位。 */
    public static final class PoolStat {

        private final Long datasourceId;

        private final String code;

        private final long revision;

        private final int active;

        private final int idle;

        private final int total;

        private final int max;

        private final int waiting;

        PoolStat(Long datasourceId, String code, long revision,
                 int active, int idle, int total, int max, int waiting) {
            this.datasourceId = datasourceId;
            this.code = code;
            this.revision = revision;
            this.active = active;
            this.idle = idle;
            this.total = total;
            this.max = max;
            this.waiting = waiting;
        }

        public Long getDatasourceId() {
            return datasourceId;
        }

        public String getCode() {
            return code;
        }

        public int getActive() {
            return active;
        }

        public int getIdle() {
            return idle;
        }

        public int getTotal() {
            return total;
        }

        public int getMax() {
            return max;
        }

        public int getWaiting() {
            return waiting;
        }
    }

    @PreDestroy
    public void close() {
        pools.values().forEach(HikariDataSource::close);
        pools.clear();
    }

    private String cacheKey(DatasourceEntity datasource) {
        return datasource.getId() + ":" + (datasource.getRevision() == null ? 0L : datasource.getRevision());
    }

    /** 同一个数据源的旧版本池要关掉，否则改一次密码就多一个永不关闭的池 */
    private void evictStale(Long datasourceId, String keepKey) {
        String prefix = datasourceId + ":";
        pools.entrySet().removeIf(entry -> {
            if (entry.getKey().startsWith(prefix) && !entry.getKey().equals(keepKey)) {
                log.info("数据源配置已变更，关闭旧连接池: {}", entry.getKey());
                entry.getValue().close();
                return true;
            }
            return false;
        });
    }

    private HikariDataSource create(DatasourceEntity datasource, String key) {
        String password = secretBox.decrypt(datasource.getPasswordEnc());
        HikariConfig config = new HikariConfig();
        config.setPoolName("nl2sql-" + datasource.getCode() + "-" + key.replace(':', '-'));
        config.setJdbcUrl(datasource.getJdbcUrl());
        config.setUsername(datasource.getUsername());
        config.setPassword(password);
        String driver = driverOf(datasource.getJdbcUrl());
        if (driver != null) {
            config.setDriverClassName(driver);
        }
        config.setMaximumPoolSize(Math.max(1, datasource.getPoolMax()));
        // 空闲不保活：业务库连接额度宝贵，用一次就还
        config.setMinimumIdle(0);
        config.setConnectionTimeout(datasource.getConnTimeoutMillis());
        config.setIdleTimeout(Math.max(MIN_IDLE_TIMEOUT_MILLIS, datasource.getIdleTimeoutMillis()));
        config.setMaxLifetime(Math.max(MIN_MAX_LIFETIME_MILLIS, datasource.getMaxLifetimeMillis()));
        config.setReadOnly(datasource.isReadOnly());
        // 只读连接不要开着自动提交做事务：单条查询用完即走
        config.setAutoCommit(true);

        log.info("建立连接池: {} url={} poolMax={} readOnly={}",
                datasource.label(), safeUrl(datasource.getJdbcUrl()),
                datasource.getPoolMax(), datasource.isReadOnly());
        return new HikariDataSource(config);
    }

    /** 按 URL 前缀选驱动。 */
    private String driverOf(String jdbcUrl) {
        if (jdbcUrl == null) {
            return null;
        }
        String url = jdbcUrl.toLowerCase();
        if (url.startsWith("jdbc:mysql:")) {
            return MYSQL_DRIVER;
        }
        if (url.startsWith("jdbc:postgresql:")) {
            return POSTGRESQL_DRIVER;
        }
        return null;
    }

    /** 日志里去掉查询串：连接串常带账号与网络参数，整串进日志等于散播内部拓扑 */
    private String safeUrl(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "-";
        }
        int mark = jdbcUrl.indexOf('?');
        return mark < 0 ? jdbcUrl : jdbcUrl.substring(0, mark);
    }
}
