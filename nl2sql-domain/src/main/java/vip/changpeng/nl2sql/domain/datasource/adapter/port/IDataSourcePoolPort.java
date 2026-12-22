package vip.changpeng.nl2sql.domain.datasource.adapter.port;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/** 业务库连接池水位（只读）。 */
public interface IDataSourcePoolPort {

    /** 当前所有活着的连接池。 */
    List<PoolSnapshot> snapshot();

    /** 单个池的快照。 */
    @Getter
    @Builder
    class PoolSnapshot {

        /** 数据源 id。 */
        private final Long datasourceId;

        /** 数据源代码。 */
        private final String code;

        /** 正在被借出的连接数 */
        private final int active;

        /** 空闲连接数 */
        private final int idle;

        /** 池内连接总数 */
        private final int total;

        /** 池上限 */
        private final int max;

        /** 等连接的线程数 */
        private final int waiting;
    }
}
