package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** 历史缓存行的"配置三维"，只用于未命中归因。 */
@Data
public class PlanCacheHistoryPO {

    private String modelTier;

    private String planFormat;

    private String semanticDigest;
}
