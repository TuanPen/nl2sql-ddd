package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.Map;

/** 一条问句日志。 */
@Getter
@Builder(toBuilder = true)
public class QueryLogVO {

    /** 数据集编码 */
    private final String datasetCode;

    /** 归属租户。 */
    private final Long tenantId;

    /** 开放平台应用 id。 */
    private final Long appId;

    /** 第三方传的终端用户标识（X-User-Ref）。 */
    private final String userRef;

    /** 浏览器会话 id（X-Session-Id），写 query_log.session_id。 */
    private final String sessionId;

    /** 用户原话（落库时截断，长度上限在服务实现里） */
    private final String question;

    private final QueryLogOutcomeEnumVO outcome;

    /** 失败或拒答发生的阶段：UNSUPPORTED / EXEC / VALIDATE …；OK 时为空 */
    private final String stage;

    /** 失败原因或拒答理由原文，可直接用于复盘 */
    private final String error;

    /** 本次命中的指标 code；列表模式或失败为空 */
    private final String metric;

    /** 实际执行的 SQL；未执行时为空 */
    private final String sqlText;

    /** {@link #sqlText} 的绑定参数，key 为 p0/p1。 */
    private final Map<String, Object> sqlParams;

    /** 语义层指纹（元数据版本） */
    private final String modelVersion;

    /** 执行轮数：自愈轮次 + 1。 */
    private final int rounds;

    private final int rowCount;

    private final long elapsedMillis;

    private final boolean cacheHit;

    /** 计划缓存未命中原因（CacheMissReasonEnumVO 的 code）；命中和"没走到缓存判定"都为空。 */
    private final String cacheMissReason;

    /** 产出通道：ir / freeform / none */
    private final String channel;

    /** 生成 SQL 之前问过几轮澄清；0 = 没问过 */
    private final int clarifyRounds;

    /** 模型档位；桩档的 token 恒为 0，统计命中率时要按它筛掉 */
    private final String modelMode;

    private final int promptTokens;

    private final int completionTokens;

    private final int cachedTokens;

    /** 召回是否足够自信；null = 命中计划缓存（没跑召回），不要当 false 统计 */
    private final Boolean confidence;
}
