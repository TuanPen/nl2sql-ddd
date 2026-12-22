package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IIndexRebuildLockPort;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/** 索引重建锁的 PostgreSQL 实现：会话级 advisory lock。 */
@Component
public class PgAdvisoryLockAdapter implements IIndexRebuildLockPort {

    private static final Logger log = LoggerFactory.getLogger(PgAdvisoryLockAdapter.class);

    /** 两段式 key 的第一段，固定命名空间。 */
    private static final int LOCK_NAMESPACE = 0x6E327371;

    private static final String SQL_TRY_LOCK = "SELECT pg_try_advisory_lock(?, ?)";

    private static final String SQL_UNLOCK = "SELECT pg_advisory_unlock(?, ?)";

    private final DataSource dataSource;

    public PgAdvisoryLockAdapter(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Optional<Handle> tryAcquire(String datasetCode) {
        int key = lockKey(datasetCode);
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            boolean acquired;
            try (PreparedStatement statement = connection.prepareStatement(SQL_TRY_LOCK)) {
                statement.setInt(1, LOCK_NAMESPACE);
                statement.setInt(2, key);
                try (ResultSet resultSet = statement.executeQuery()) {
                    acquired = resultSet.next() && resultSet.getBoolean(1);
                }
            }
            if (!acquired) {
                // 没拿到就把连接还回去，别一直占着池子里的一个名额
                connection.close();
                return Optional.empty();
            }
            return Optional.of(new AdvisoryLockHandle(connection, key));
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new IllegalStateException("获取索引重建锁失败: " + datasetCode, e);
        }
    }

    /** 数据集编码 → 锁 key 的第二段。 */
    private int lockKey(String datasetCode) {
        return datasetCode == null ? 0 : datasetCode.hashCode();
    }

    private void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            log.warn("归还重建锁连接失败（连接已失效时无副作用）：{}", e.getMessage());
        }
    }

    /** 锁句柄：持有一个专用连接，close 时在同一会话上解锁并归还。 */
    private final class AdvisoryLockHandle implements Handle {

        private final Connection connection;

        private final int key;

        private boolean released;

        private AdvisoryLockHandle(Connection connection, int key) {
            this.connection = connection;
            this.key = key;
        }

        @Override
        public synchronized void close() {
            if (released) {
                return;
            }
            released = true;
            try (PreparedStatement statement = connection.prepareStatement(SQL_UNLOCK)) {
                statement.setInt(1, LOCK_NAMESPACE);
                statement.setInt(2, key);
                statement.execute();
            } catch (SQLException e) {
                // 解锁失败时连接本身通常已经断了，PG 会随会话释放锁；但如果是别的原因， 锁会留在这个池化连接上，所以这里必须留下可定位的日志，别只打 debug
                log.error("释放索引重建锁失败，该数据集可能需重启才能再次重建: key={}", key, e);
            } finally {
                // 无论如何都要还连接：句柄出了 try-with-resources 就没人持有它了
                closeQuietly(connection);
            }
        }
    }
}
