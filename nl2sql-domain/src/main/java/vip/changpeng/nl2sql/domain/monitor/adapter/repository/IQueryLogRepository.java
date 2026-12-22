package vip.changpeng.nl2sql.domain.monitor.adapter.repository;

import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogBriefVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.TriageStatusEnumVO;

import java.util.List;

/** 问句日志仓储。 */
public interface IQueryLogRepository {

    /** 追加一条日志。 */
    Long save(QueryLogVO log);

    /** 按 id 取一条日志的管理台视图。 */
    QueryLogBriefVO findBrief(Long id);

    /** 按 id + 应用取日志（开放平台反馈的归属判据）。 */
    QueryLogBriefVO findBriefForApp(Long id, Long appId);

    /** 带负面反馈的日志（问题队列）。 */
    List<QueryLogBriefVO> listWithNegativeFeedback(String datasetCode, Long tenantId,
                                                   TriageStatusEnumVO triageStatus, int limit);

    /** 系统失败的日志（outcome <> 'OK'）。 */
    List<QueryLogBriefVO> listFailed(String datasetCode, Long tenantId,
                                     TriageStatusEnumVO triageStatus, int limit);

    /** 流转处理状态。 */
    int applyTriage(Long id, Long tenantId, TriageStatusEnumVO expectedFrom,
                    TriageStatusEnumVO target, String note, String fixRef);

    // 管理台观测（管理台补齐）

    /** 详情：含 SQL 与 IR。 */
    vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogDetailVO findDetail(Long id, Long tenantId);

    /** 分页列表（不含 SQL）。 */
    List<QueryLogBriefVO> page(String datasetCode, Long tenantId, String outcome,
                               int offset, int limit);

    /** 与 {@link #page} 同条件的总数 */
    int count(String datasetCode, Long tenantId, String outcome);

    /** 按天聚合。 */
    List<java.util.Map<String, Object>> dailyStats(String datasetCode, Long tenantId, int days);

    /** 渠道分布：每项含 channel / total */
    List<java.util.Map<String, Object>> channelStats(String datasetCode, Long tenantId, int days);
}
