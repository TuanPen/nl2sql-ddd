package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** 语义计划缓存行。 */
@Data
public class PlanCachePO {

    private String cacheKey;

    private String datasetCode;

    private Long tenantId;

    private String questionNorm;

    private String modelTier;

    private String planFormat;

    private String semanticDigest;

    /** jsonb，写成字符串传进来，由 SQL 强转 */
    private String planJson;

    private Integer hitCount;

    private OffsetDateTime createdAt;

    private OffsetDateTime lastHitAt;
}
