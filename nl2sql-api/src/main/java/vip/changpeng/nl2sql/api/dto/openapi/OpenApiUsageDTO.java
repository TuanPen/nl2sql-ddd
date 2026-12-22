package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;

/** GET /openapi/v1/stats/usage 的响应。 */
@Data
@Builder
public class OpenApiUsageDTO {

    private long appId;

    private int days;

    private long total;

    private long ok;

    private long refused;

    private long failed;

    private long empty;

    private long clarify;

    private long cacheHits;

    /** 0~1；total 为 0 时是 0，不是 NaN */
    private double cacheHitRate;

    private long avgElapsedMs;

    private long promptTokens;

    private long completionTokens;

    private long cachedTokens;

    private OffsetDateTime firstAt;

    private OffsetDateTime lastAt;
}
