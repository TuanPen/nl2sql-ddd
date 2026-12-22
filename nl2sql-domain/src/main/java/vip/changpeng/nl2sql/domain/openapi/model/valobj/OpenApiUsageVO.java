package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

/** 一个应用在某段时间窗内的用量汇总。 */
@Getter
@Builder
public class OpenApiUsageVO {

    private final long appId;

    private final int days;

    private final long total;

    private final long ok;

    private final long refused;

    private final long failed;

    private final long empty;

    private final long clarify;

    private final long cacheHits;

    private final long avgElapsedMs;

    private final long promptTokens;

    private final long completionTokens;

    private final long cachedTokens;

    /** 窗口内第一条日志；没有调用时为 null */
    private final OffsetDateTime firstAt;

    /** 窗口内最后一条日志；没有调用时为 null */
    private final OffsetDateTime lastAt;
}
