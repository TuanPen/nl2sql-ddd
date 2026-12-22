package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricViewDTO;

import java.util.List;

/** 指标维护用例（/api/admin/meta/metrics）。 */
public interface IMetaMetricCase {

    /** 新增一条指标。 */
    MetaMetricSaveResultDTO create(String datasetCode, Long actingTenantId, MetaMetricSaveDTO dto);

    /** 更新一条未归档的指标。 */
    MetaMetricSaveResultDTO update(String datasetCode, Long actingTenantId, String code, MetaMetricSaveDTO dto);

    /** 软删一条指标。 */
    void archive(String datasetCode, Long actingTenantId, String code);

    /** 列出未归档的指标（已归档的不返回：它们不参与问答，列出来只会让人以为还在生效）。 */
    List<MetaMetricViewDTO> list(String datasetCode, Long actingTenantId);
}
