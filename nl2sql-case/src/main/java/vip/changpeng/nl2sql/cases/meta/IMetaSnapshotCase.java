package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaValidateResultDTO;

/** 语义层编辑器的读写用例（{@code /api/admin/datasets/{code}/meta}）。 */
public interface IMetaSnapshotCase {

    /** 读一份完整快照。 */
    MetaSnapshotDTO load(String datasetCode, Long actingTenantId);

    /** 用快照覆盖语义层。 */
    int save(String datasetCode, Long actingTenantId, MetaSnapshotDTO snapshot);

    /** 校验快照（不落库）。 */
    MetaValidateResultDTO validate(String datasetCode, Long actingTenantId, MetaSnapshotDTO snapshot);

    /** 把列标记为已确认。 */
    int confirmColumns(String datasetCode, Long actingTenantId, String tableName);

    int confirmMetrics(String datasetCode, Long actingTenantId);

    int confirmRelations(String datasetCode, Long actingTenantId);
}
