package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDiagnosisDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricSuggestionDTO;

import java.util.List;
import java.util.Map;

/** 指标候选用例：发现候选、解释为什么空、把选中的采纳成指标。 */
public interface IMetricMiningCase {

    /** 从问答日志挖掘指标草稿。 */
    List<MetricDraftDTO> drafts(String datasetCode, Long actingTenantId, int days);

    /** 同一次挖掘的诊断：为什么有/没有草稿。 */
    MetricDraftDiagnosisDTO diagnosis(String datasetCode, Long actingTenantId, int days);

    /** 从列结构推导的比率指标建议。 */
    List<MetricSuggestionDTO> suggestions(String datasetCode, Long actingTenantId);

    /** 采纳草稿。 */
    Map<String, Object> adoptDrafts(String datasetCode, Long actingTenantId, List<String> codes);
}
