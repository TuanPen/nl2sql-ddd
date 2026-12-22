package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.QueryLogPO;

import java.util.List;

/** query_log 数据访问接口。 */
public interface IQueryLogDao {

    /** 插入一条日志，回填自增主键。 */
    int insert(QueryLogPO log);

    /** 按 id 取一条日志的管理台视图（不含 sql_text / ir，见 DDL 注释）。 */
    QueryLogPO selectBrief(@Param("id") Long id);

    /** 详情视图（含 sql_text / ir）。 */
    QueryLogPO selectDetail(@Param("id") Long id, @Param("tenantId") Long tenantId);

    /** 详情（不按租户过滤）。 */
    QueryLogPO selectDetailAnyTenant(@Param("id") Long id);

    /** 按数据集分页列出（管理台日志页）。 */
    java.util.List<QueryLogPO> selectPage(@Param("datasetCode") String datasetCode,
                                          @Param("tenantId") Long tenantId,
                                          @Param("outcome") String outcome,
                                          @Param("offset") int offset,
                                          @Param("limit") int limit);

    /** 与 {@link #selectPage} 同条件的总数，用于分页器 */
    int countPage(@Param("datasetCode") String datasetCode,
                  @Param("tenantId") Long tenantId,
                  @Param("outcome") String outcome);

    /** 按天统计（日志页顶部图）。 */
    java.util.List<java.util.Map<String, Object>> selectDailyStats(
            @Param("datasetCode") String datasetCode,
            @Param("tenantId") Long tenantId,
            @Param("days") int days);

    /** 渠道分布（通道 A / B / NONE 各多少） */
    java.util.List<java.util.Map<String, Object>> selectChannelStats(
            @Param("datasetCode") String datasetCode,
            @Param("tenantId") Long tenantId,
            @Param("days") int days);

    /** 开放平台反馈：归属条件进 WHERE，不存在与不属于本应用返回同一个 null */
    QueryLogPO selectBriefForApp(@Param("id") Long id, @Param("appId") Long appId);

    /** 带负面判断的日志。 */
    List<QueryLogPO> selectWithNegativeFeedback(@Param("datasetCode") String datasetCode,
                                                @Param("tenantId") Long tenantId,
                                                @Param("triageStatus") String triageStatus,
                                                @Param("positiveVerdicts") List<String> positiveVerdicts,
                                                @Param("limit") int limit);

    /** 系统失败的日志（outcome <> 'OK'）。 */
    List<QueryLogPO> selectFailed(@Param("datasetCode") String datasetCode,
                                  @Param("tenantId") Long tenantId,
                                  @Param("triageStatus") String triageStatus,
                                  @Param("limit") int limit);

    /** 流转处理状态，带乐观锁（expectedFrom 进 WHERE）。 */
    int applyTriage(@Param("id") Long id,
                    @Param("tenantId") Long tenantId,
                    @Param("expectedFrom") String expectedFrom,
                    @Param("target") String target,
                    @Param("note") String note,
                    @Param("fixRef") String fixRef);
}
