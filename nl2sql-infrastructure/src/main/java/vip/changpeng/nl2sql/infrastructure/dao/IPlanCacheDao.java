package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCacheHistoryPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCachePO;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCacheQuestionPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCacheStatsPO;

import java.util.List;

/** 计划缓存数据访问。 */
public interface IPlanCacheDao {

    /** 按 key 取一条，没有时返回 null（MyBatis 单行查询的约定） */
    PlanCachePO selectByKey(@Param("cacheKey") String cacheKey);

    /** 写入或刷新。 */
    int upsert(PlanCachePO po);

    /** 记一次命中。 */
    int touchHit(@Param("cacheKey") String cacheKey);

    int deleteByKey(@Param("cacheKey") String cacheKey);

    /** 同数据集、同租户、同问句下缓存过的配置（只取三维，按写入时间倒序）。 */
    List<PlanCacheHistoryPO> selectHistoryByQuestion(@Param("datasetCode") String datasetCode,
                                                     @Param("tenantId") long tenantId,
                                                     @Param("questionNorm") String questionNorm,
                                                     @Param("limit") int limit);

    /** 聚合现状：总数 / 近 7 天 / 近 30 天 / 指纹已变 */
    PlanCacheStatsPO selectStats(@Param("datasetCode") String datasetCode,
                                 @Param("tenantId") long tenantId,
                                 @Param("currentDigest") String currentDigest);

    /** 作废但仍被用过的问句，按最后使用时间倒序 */
    List<PlanCacheQuestionPO> selectStaleQuestions(@Param("datasetCode") String datasetCode,
                                                   @Param("tenantId") long tenantId,
                                                   @Param("currentDigest") String currentDigest,
                                                   @Param("limit") int limit);
}
