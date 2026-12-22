package vip.changpeng.nl2sql.domain.retrieval.adapter.port;

import java.util.Optional;

/** 索引重建的互斥锁（跨进程）。 */
public interface IIndexRebuildLockPort {

    /** 尝试获取某数据集的重建锁， 不阻塞 。 */
    Optional<Handle> tryAcquire(String datasetCode);

    /** 锁句柄。 */
    interface Handle extends AutoCloseable {

        @Override
        void close();
    }
}
