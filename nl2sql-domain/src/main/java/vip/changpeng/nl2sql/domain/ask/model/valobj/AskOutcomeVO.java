package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.util.List;
import java.util.Map;

/** 一次问答的最终产物：走哪条通道、拿到什么结论、为什么要这么做。 */
@Getter
@Builder
public class AskOutcomeVO {

    /** 最终结局 */
    private final AskStatusEnumVO status;

    /** 由哪条通道产出 */
    private final AskChannelEnumVO channel;

    /** 结果集（已脱敏）；拒答与失败时为空结果 */
    private final QueryResultVO result;

    /** 实际执行的 SQL；未执行时为 null */
    private final String sql;

    /** {@link #sql} 的绑定参数（p0 → 2025-01-01）。 */
    private final Map<String, Object> params;

    /** 通道 A 使用的 IR；通道 B 或无产出时为 null */
    private final QueryIRVO ir;

    /** 召回结果；计划缓存命中时为 null。 */
    private final RecallResultVO recall;

    /** 是否命中计划缓存（仅通道 A 可能为 true） */
    private final boolean cacheHit;

    /** 拒答原因，可直接展示给用户 */
    private final String unsupported;

    /** 需要澄清的问题（仅 AskStatusEnumVO） */
    @Builder.Default
    private final List<FreeformClarifyVO> clarify = List.of();

    /** 通道 B 替用户做的假设。 */
    @Builder.Default
    private final List<String> assumptions = List.of();

    /** 用户自己确认过的口径（澄清答过的、改写过的假设），一行一条。 */
    @Builder.Default
    private final List<String> confirmed = List.of();

    /** 通道 B 声明的列名 → 业务名，前端表头用 */
    @Builder.Default
    private final Map<String, String> labels = Map.of();

    /** 通道 B 声明的维度列，决定图表形态 */
    @Builder.Default
    private final List<String> dimensions = List.of();

    /** 通道 B 的取数思路，写进答案让用户能核对 */
    private final String reasoning;

    /** 路由过程说明：走了哪条通道、为什么、跳过或失败的原因 */
    @Builder.Default
    private final List<String> notes = List.of();

    /** 观测快照：token、档位、召回置信、自愈轮次、语义层指纹。 */
    private final AskObservationVO observation;

    /** 端到端耗时，两个通道合计 */
    private final long elapsedMillis;

    /** 预览句柄（只有 preview 路径会给）。 */
    private final String planId;

    /** 这次实际按什么口径问的（原始问句 + 已确认的补充）。 */
    private final String question;

    /** 有数据可交付 */
    public boolean answered() {
        return status == AskStatusEnumVO.ANSWERED;
    }

    /** 查过了，确实没有数据 */
    public boolean emptyResult() {
        return status == AskStatusEnumVO.EMPTY;
    }

    public boolean needsClarify() {
        return status == AskStatusEnumVO.CLARIFY;
    }

    public boolean refused() {
        return status == AskStatusEnumVO.REFUSED;
    }

    public boolean failed() {
        return status == AskStatusEnumVO.FAILED;
    }

    /** 是否由模型直写 SQL 产出：前端据此提示"请核对口径" */
    public boolean byFreeform() {
        return channel == AskChannelEnumVO.FREEFORM;
    }
}
