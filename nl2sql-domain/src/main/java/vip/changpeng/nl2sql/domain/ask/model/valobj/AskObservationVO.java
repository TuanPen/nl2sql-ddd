package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;

/** 一次问答的观测快照：模型用了多少、召回靠不靠谱、自愈了几轮、语义层是哪一版。 */
@Getter
@Builder
public class AskObservationVO {

    /** 模型档位 */
    private final String modelMode;

    /** 产出方：真实模型 / 离线桩 / 预置脚本。 */
    private final LlmOriginEnumVO origin;

    private final int promptTokens;

    private final int completionTokens;

    /** 其中命中服务端 prompt 缓存的输入 token */
    private final int cachedTokens;

    /** 自愈实际轮数；0 = 没走自愈 */
    private final int healRounds;

    /** 语义层指纹（四张元数据表折成的 md5）。 */
    private final String semanticDigest;

    /** 召回用的向量模式；命中计划缓存时为 null（没跑召回） */
    private final String vectorMode;

    /** 召回是否足够自信；命中计划缓存时为 null */
    private final Boolean confidence;

    /** 计划缓存未命中原因；命中、或没走到缓存判定时为 null。 */
    private final CacheMissReasonEnumVO cacheMissReason;

    /** 把通道 A 的计划与通道 B 的产物各一份用量合成一份。 */
    public static AskObservationVO of(LlmUsageVO usage, int healRounds, String semanticDigest,
                                      RecallResultVO recall) {
        return of(usage, healRounds, semanticDigest, recall, null);
    }

    /** 带上未命中原因的一版。 */
    public static AskObservationVO of(LlmUsageVO usage, int healRounds, String semanticDigest,
                                      RecallResultVO recall, CacheMissReasonEnumVO cacheMissReason) {
        LlmUsageVO safe = usage == null ? LlmUsageVO.none(null, null) : usage;
        return AskObservationVO.builder()
                .modelMode(safe.getModelMode())
                .origin(safe.getOrigin())
                .promptTokens(safe.getPromptTokens())
                .completionTokens(safe.getCompletionTokens())
                .cachedTokens(safe.getCachedTokens())
                .healRounds(healRounds)
                .semanticDigest(semanticDigest)
                .vectorMode(recall == null ? null : recall.getVectorMode())
                .confidence(recall == null ? null : recall.isConfidence())
                .cacheMissReason(cacheMissReason)
                .build();
    }

    public int totalTokens() {
        return promptTokens + completionTokens;
    }

    /** 输入 token 的缓存命中比例（0~1）；没有输入 token 时返回 0 */
    public double cachedRatio() {
        if (promptTokens <= 0 || cachedTokens <= 0) {
            return 0.0D;
        }
        return Math.min(1.0D, (double) cachedTokens / promptTokens);
    }

    public String originCode() {
        return origin == null ? null : origin.getCode();
    }
}
