package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** 一条作废缓存对应的问句。 */
@Data
public class PlanCacheQuestionPO {

    private String questionNorm;

    private OffsetDateTime lastUsedAt;
}
