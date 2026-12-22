package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;

/** 一条被作废的缓存对应的问句。 */
@Data
@Builder
public class CacheStatusQuestionDTO {

    private String question;

    /** 最后一次被用到的时刻；从未命中过则为写入时刻 */
    private OffsetDateTime lastUsedAt;
}
