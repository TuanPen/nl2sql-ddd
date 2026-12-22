package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;

/** 从物理库内省表结构，合并进当前语义层。 */
public interface IIntrospectCase {

    /** 内省并合并。 */
    MergeResult introspect(String datasetCode, Long actingTenantId,
                           boolean withSamples, String schema);

    /** 合并结果。 */
    @lombok.Getter
    @lombok.Builder
    class MergeResult {

        /** 合并后的快照（未落库） */
        private final MetaSnapshotDTO snapshot;

        /** 新增的表数（库里新增的） */
        private final int addedTables;

        /** 新增的列数 */
        private final int addedColumns;

        /** 库里的表总数（用于提示"读到了多少"） */
        private final int scannedTables;
    }
}
