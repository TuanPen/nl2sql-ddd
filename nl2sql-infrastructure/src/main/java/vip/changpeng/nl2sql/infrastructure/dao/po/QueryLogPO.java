package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** query_log 的持久化对象。 */
@Data
public class QueryLogPO {

    private Long id;
    private String datasetId;
    private Long tenantId;

    /** 开放平台应用 id；内部调用为 null。 */
    private Long appId;
    private String userRef;
    /** 浏览器会话 id；无会话时为 null，历史接口只查同一会话的行 */
    private String sessionId;
    private String question;
    private String outcome;
    private String stage;
    private String error;
    private String metric;
    private String sqlText;

    /** sql_text 的绑定参数的 JSON 文本（列是 jsonb）。 */
    private String sqlParams;

    /** IR 的 JSON 文本。 */
    private String ir;
    private String modelVersion;
    private Integer rounds;
    private Integer rowCount;
    private Long elapsedMs;
    private Boolean cacheHit;

    /** 未命中原因（CacheMissReasonEnumVO 的 code）；命中或未走到缓存判定为 null */
    private String cacheMissReason;
    private String channel;
    private Integer clarifyRounds;
    private String modelMode;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer cachedTokens;
    private Boolean confidence;

    /** 处理状态（NEW / ACKED / FIXED / IGNORED）；读侧用，写入交给 applyTriage */
    private String triageStatus;
    private String triageNote;
    private String fixRef;
    private OffsetDateTime triagedAt;
    private OffsetDateTime createdAt;

    /** 挂在日志上的判断编码，'|' 拼接（与 meta 的 text[] 同一套约定）。 */
    private String verdicts;
}
