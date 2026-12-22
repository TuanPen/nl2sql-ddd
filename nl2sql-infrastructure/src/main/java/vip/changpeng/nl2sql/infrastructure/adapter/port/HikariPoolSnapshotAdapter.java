package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IDataSourcePoolPort;
import vip.changpeng.nl2sql.infrastructure.gateway.JdbcDataSourceRegistry;

import java.util.ArrayList;
import java.util.List;

/** 连接池水位端口的实现：把 JdbcDataSourceRegistry 的池快照翻译成领域端口形状。 */
@Component
public class HikariPoolSnapshotAdapter implements IDataSourcePoolPort {

    private final JdbcDataSourceRegistry registry;

    public HikariPoolSnapshotAdapter(JdbcDataSourceRegistry registry) {
        this.registry = registry;
    }

    @Override
    public List<PoolSnapshot> snapshot() {
        List<PoolSnapshot> out = new ArrayList<>();
        try {
            for (JdbcDataSourceRegistry.PoolStat stat : registry.snapshot()) {
                out.add(PoolSnapshot.builder()
                        .datasourceId(stat.getDatasourceId())
                        .code(stat.getCode())
                        .active(stat.getActive())
                        .idle(stat.getIdle())
                        .total(stat.getTotal())
                        .max(stat.getMax())
                        .waiting(stat.getWaiting())
                        .build());
            }
        } catch (RuntimeException e) {
            // 看板是"看"的：读不到就当作没有池，不让整页变成错误页
            return List.of();
        }
        return out;
    }
}
