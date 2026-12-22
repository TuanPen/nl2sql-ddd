package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/** 一次模型调用的结果。 */
@Getter
@Builder
@AllArgsConstructor
public class LlmResponseVO {

    /** 正文；失败时为空串而不是 null，避免调用方满屏判空 */
    private final String content;

    /** 实际使用的模型标识，进 debug 响应 */
    private final String model;

    /** 输入 token */
    private final int promptTokens;

    /** 输出 token */
    private final int completionTokens;

    /** 其中命中服务端 prompt 缓存的输入 token。 */
    private final int cachedTokens;

    /** 产出方：真实模型 / 离线桩。 */
    @Builder.Default
    private final LlmOriginEnumVO origin = LlmOriginEnumVO.REAL;

    /** 耗时（毫秒） */
    private final long elapsedMillis;

    /** 是否因长度上限被截断 */
    private final boolean truncated;

    public static LlmResponseVO empty(String model, long elapsedMillis) {
        return LlmResponseVO.builder().content("").model(model).elapsedMillis(elapsedMillis).build();
    }

    public boolean isEmpty() {
        return content == null || content.isBlank();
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
}
