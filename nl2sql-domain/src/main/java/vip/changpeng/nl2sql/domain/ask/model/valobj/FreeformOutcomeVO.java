package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.List;
import java.util.Map;

/** 一次通道 B 调用的产物。 */
@Getter
@Builder
public class FreeformOutcomeVO {

    /** 本轮状态 */
    private final FreeformStatusEnumVO status;

    /** 过了安全网关的 SQL；仅 FreeformStatusEnumVO 时非空 */
    private final String sql;

    /** 模型对自己算法的说明 */
    private final String reasoning;

    /** 模型替用户做的假设 */
    @Builder.Default
    private final List<String> assumptions = List.of();

    /** 别名 → 中文表头 */
    @Builder.Default
    private final Map<String, String> labels = Map.of();

    /** 维度别名 */
    @Builder.Default
    private final List<String> dimensions = List.of();

    /** 需要用户回答的问题；仅 FreeformStatusEnumVO 时非空 */
    @Builder.Default
    private final List<FreeformClarifyVO> clarify = List.of();

    /** 拒答原因 */
    private final String refuseReason;

    /** 本轮是第几轮澄清（调用方据此累加，并判断是否还有轮次） */
    private final int clarifyRound;

    /** 实际用了几轮模型调用 */
    private final int rounds;

    /** 这几轮花了多少 token。 */
    private final LlmUsageVO usage;

    /** 过程说明：跳过原因、网关拒绝、重试等，进 SSE stage 与日志 */
    @Builder.Default
    private final List<String> notes = List.of();

    public boolean executable() {
        return status == FreeformStatusEnumVO.SQL;
    }

    public boolean needsClarify() {
        return status == FreeformStatusEnumVO.CLARIFY;
    }

    public boolean refused() {
        return status == FreeformStatusEnumVO.REFUSE;
    }

    public boolean skipped() {
        return status == FreeformStatusEnumVO.SKIPPED;
    }

    public static FreeformOutcomeVO skipped(List<String> notes) {
        return FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.SKIPPED)
                .notes(notes == null ? List.of() : notes)
                .build();
    }
}
