package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.ExampleViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.QueryLogViewDTO;

import java.util.List;
import java.util.Map;

/** 管理台的示例库与问答日志（/api/admin/examples、/api/admin/query-logs）。 */
public interface IObservabilityCase {

    // 示例库

    /** 列示例。 */
    List<ExampleViewDTO> listExamples(String datasetCode, Long actingTenantId, String kind);

    /** 新增示例，返回新行 id */
    long createExample(String datasetCode, Long actingTenantId, ExampleViewDTO dto);

    int deleteExample(String datasetCode, Long actingTenantId, long id);

    /** 从问答日志推荐可转成示例的候选。 */
    Map<String, Object> exampleCandidates(String datasetCode, Long actingTenantId, int limit);

    /** 把选中的日志转成示例。 */
    Map<String, Object> adoptCandidates(String datasetCode, Long actingTenantId, List<Long> queryLogIds);

    // 问答日志

    /** 分页列日志（不含 SQL）。 */
    Map<String, Object> listLogs(String datasetCode, Long actingTenantId,
                                 String outcome, int page, int size);

    /** 日志详情（含 SQL 与 IR）。 */
    QueryLogViewDTO getLog(String datasetCode, Long actingTenantId, long id);

    /** 日志详情（不需要 dataset）。 */
    QueryLogViewDTO getLogByTenant(long id, Long actingTenantId);

    /** 顶部统计。 */
    Map<String, Object> logStats(String datasetCode, Long actingTenantId, int days);

    // 指标辅助

    /** 各指标的差评汇总。 */
    List<Map<String, Object>> metricFeedback(String datasetCode, Long actingTenantId);

    /** 某个指标的口径建议。 */
    Map<String, Object> filterSuggestions(String datasetCode, Long actingTenantId, String metricCode);
}
