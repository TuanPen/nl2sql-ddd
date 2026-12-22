package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Builder;
import lombok.Data;

/** 问答的观测字段：模型用了多少、召回靠不靠谱、自愈了几轮。 */
@Data
@Builder
public class AskDebugDTO {

    /** 模型档位，如 openai-compatible:deepseek-chat */
    private String modelMode;

    /** 产出方：real / stub / scripted。 */
    private String origin;

    /** 召回用的向量模式；命中计划缓存时为 null（没跑召回） */
    private String vectorMode;

    /** 召回是否足够自信；null = 命中计划缓存，不要当 false 读 */
    private Boolean confidence;

    private int promptTokens;

    private int completionTokens;

    /** 其中命中服务端 prompt 缓存的输入 token */
    private int cachedTokens;

    /** 输入 token 的缓存命中比例（0~1）。 */
    private double cachedRatio;

    /** 自愈实际轮数；0 = 没走自愈 */
    private int healRounds;

    /** 语义层指纹：答错率按版本对比才有意义 */
    private String semanticDigest;
}
