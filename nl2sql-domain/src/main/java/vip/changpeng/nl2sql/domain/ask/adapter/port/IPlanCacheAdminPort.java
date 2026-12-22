package vip.changpeng.nl2sql.domain.ask.adapter.port;

import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheStatsVO;

/** 计划缓存的只读观测端口——给管理台看"现在攒了多少、多少是死的"。 */
public interface IPlanCacheAdminPort {

    /** 统计一个数据集在一个租户下的缓存现状。 */
    PlanCacheStatsVO stats(String datasetCode, long tenantId, String currentDigest, int topQuestions);
}
