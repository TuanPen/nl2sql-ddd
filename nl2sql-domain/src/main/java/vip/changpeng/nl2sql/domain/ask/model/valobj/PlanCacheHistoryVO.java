package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 一条历史计划缓存行的"配置指纹"：只有定位未命中原因所需的三维。 */
@Getter
@Builder
public class PlanCacheHistoryVO {

    /** 模型档位（provider:model） */
    private final String modelTier;

    /** 计划格式：版本 + 提示词形状 */
    private final String planFormat;

    /** 语义层指纹 */
    private final String semanticDigest;
}
