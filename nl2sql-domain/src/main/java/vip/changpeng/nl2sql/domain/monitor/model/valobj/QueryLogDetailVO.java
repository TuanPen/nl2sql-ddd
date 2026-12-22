package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

/** 一条问答日志的 详情 （含 SQL 与 IR）。 */
@Getter
@Builder
public class QueryLogDetailVO {

    private final Long id;

    private final String datasetCode;

    private final Long tenantId;

    private final String question;

    /** OK / EMPTY / CLARIFY / REFUSED / FAILED */
    private final String outcome;

    private final String stage;

    private final String error;

    private final String metric;

    /** 已执行的 SQL（通道 A 编译产物或通道 B 直写） */
    private final String sqlText;

    /** {@link #sqlText} 的绑定参数（JSON 文本，如 {@code {"p0":"2025-01-01"}}）。 */
    private final String sqlParams;

    /** IR 的 JSON 文本（只有通道 A 有） */
    private final String ir;

    /** ir / freeform / null（没跑到生成） */
    private final String channel;

    private final String modelVersion;

    private final String modelMode;

    /** 自愈轮次 */
    private final Integer rounds;

    private final Integer rowCount;

    private final Long elapsedMs;

    private final Boolean cacheHit;

    /** 未命中归因（七档之一），命中时为 null */
    private final String cacheMissReason;

    private final Integer clarifyRounds;

    private final Integer promptTokens;

    private final Integer completionTokens;

    private final Integer cachedTokens;

    private final Boolean confidence;

    private final TriageStatusEnumVO triageStatus;

    private final String triageNote;

    private final OffsetDateTime createdAt;
}
