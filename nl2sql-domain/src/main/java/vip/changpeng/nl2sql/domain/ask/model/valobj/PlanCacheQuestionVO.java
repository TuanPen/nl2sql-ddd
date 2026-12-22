package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

/** 一条作废缓存对应的问题。 */
@Getter
@Builder
public class PlanCacheQuestionVO {

    /** 归一化问句 */
    private final String question;

    /** 最后一次被用到的时刻；从未命中过则为写入时刻 */
    private final OffsetDateTime lastUsedAt;
}
