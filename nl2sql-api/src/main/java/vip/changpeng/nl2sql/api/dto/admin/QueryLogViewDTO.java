package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 一条问答日志（管理台详情视图）。 */
@Data
@Builder
public class QueryLogViewDTO {

    private Long id;

    private String datasetCode;

    private String question;

    /** OK / EMPTY / CLARIFY / REFUSED / FAILED */
    private String outcome;

    private String stage;

    private String error;

    private String metric;

    private String channel;

    /** 只有详情接口给 */
    private String sql;

    /** {@link #sql} 的绑定参数（JSON 文本，{@code {"p0":"2025-01-01"}}）。 */
    private String sqlParams;

    /** 只有详情接口给 */
    private String ir;

    private String modelVersion;

    private String modelMode;

    private Integer rounds;

    private Integer rowCount;

    private Long elapsedMs;

    private Boolean cacheHit;

    private String cacheMissReason;

    private Integer clarifyRounds;

    private Integer promptTokens;

    private Integer completionTokens;

    private String triageStatus;

    private String triageNote;

    private String createdAt;
}
