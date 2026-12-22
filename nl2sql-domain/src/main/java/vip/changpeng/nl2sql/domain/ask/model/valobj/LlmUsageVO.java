package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;

/** 一次问答里模型用了多少 token、由谁产出。 */
@Getter
@Builder
public class LlmUsageVO {

    /** 模型档位，形如 openai-compatible:deepseek-chat；缓存 key 与统计都按它分桶 */
    private final String modelMode;

    /** 产出方：真实模型 / 离线桩 / 预置脚本 */
    private final LlmOriginEnumVO origin;

    private final int promptTokens;

    private final int completionTokens;

    /** 其中命中服务端 prompt 缓存的输入 token */
    private final int cachedTokens;

    /** 一次模型都没调（命中缓存、或直接拒答）时的用量：档位保留，token 全 0 */
    public static LlmUsageVO none(String modelMode, LlmOriginEnumVO origin) {
        return LlmUsageVO.builder().modelMode(modelMode).origin(origin).build();
    }

    /** 从一次模型响应取用量 */
    public static LlmUsageVO of(String modelMode, LlmResponseVO response) {
        if (response == null) {
            return none(modelMode, null);
        }
        return LlmUsageVO.builder()
                .modelMode(modelMode)
                .origin(response.getOrigin())
                .promptTokens(response.getPromptTokens())
                .completionTokens(response.getCompletionTokens())
                .cachedTokens(response.getCachedTokens())
                .build();
    }

    /** 累加另一次调用。 */
    public LlmUsageVO plus(LlmUsageVO other) {
        if (other == null) {
            return this;
        }
        return LlmUsageVO.builder()
                .modelMode(modelMode != null ? modelMode : other.modelMode)
                .origin(origin != null ? origin : other.origin)
                .promptTokens(promptTokens + other.promptTokens)
                .completionTokens(completionTokens + other.completionTokens)
                .cachedTokens(cachedTokens + other.cachedTokens)
                .build();
    }

    public int totalTokens() {
        return promptTokens + completionTokens;
    }

    /** 输入 token 的缓存命中比例（0~1）。 */
    public double cachedRatio() {
        if (promptTokens <= 0 || cachedTokens <= 0) {
            return 0.0D;
        }
        return Math.min(1.0D, (double) cachedTokens / promptTokens);
    }

    /** 产出方编码，落库与进响应都用它；未知时返回 null */
    public String originCode() {
        return origin == null ? null : origin.getCode();
    }
}
