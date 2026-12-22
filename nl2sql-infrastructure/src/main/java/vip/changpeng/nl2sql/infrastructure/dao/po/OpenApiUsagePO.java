package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** 用量汇总的行形态。 */
@Data
public class OpenApiUsagePO {

    private Long total;
    private Long ok;
    private Long refused;
    private Long failed;
    private Long empty;
    private Long clarify;
    private Long cacheHits;
    private Long avgElapsedMs;
    private Long promptTokens;
    private Long completionTokens;
    private Long cachedTokens;
    private OffsetDateTime firstAt;
    private OffsetDateTime lastAt;
}
