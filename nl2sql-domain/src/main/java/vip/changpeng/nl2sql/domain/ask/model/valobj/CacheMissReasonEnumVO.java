package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 计划缓存未命中的原因（落在 query_log.cache_miss_reason）。 */
@Getter
@AllArgsConstructor
public enum CacheMissReasonEnumVO {

    /** 该数据集下这条问句从来没有过计划。 */
    NO_ENTRY("NO_ENTRY", "从未缓存过"),

    /** 同档位、同格式下有过计划，只是语义指纹变了。 */
    DIGEST_CHANGED("DIGEST_CHANGED", "语义层已变更"),

    /** 同档位下有过计划，但 plan_format 不同。 */
    FORMAT_CHANGED("FORMAT_CHANGED", "计划格式已升级"),

    /** 有过计划，但模型档位不同（换了 provider / model，或从桩档切到真实档） */
    TIER_CHANGED("TIER_CHANGED", "模型档位已切换"),

    /** 找到了计划，但用当前语义层复验不通过，已就地淘汰。 */
    REVALIDATE_FAILED("REVALIDATE_FAILED", "缓存计划复验不通过"),

    /** 语义指纹读不到，本次整条缓存被跳过（读也不读、写也不写） */
    SKIP_NO_DIGEST("SKIP_NO_DIGEST", "语义层指纹不可用"),

    /** 读缓存抛了异常，按未命中处理 */
    READ_FAILED("READ_FAILED", "缓存读取失败");

    private final String code;

    private final String info;

    /** 严格解析，不认识就返回 null。 */
    public static CacheMissReasonEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (CacheMissReasonEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }

    /** 按"最接近当前配置的那一行差在哪一维"归因。 */
    public static CacheMissReasonEnumVO diagnose(String currentTier, String currentFormat,
                                                 List<PlanCacheHistoryVO> history) {
        if (history == null || history.isEmpty()) {
            return NO_ENTRY;
        }
        boolean sameTier = false;
        for (PlanCacheHistoryVO row : history) {
            if (row == null) {
                continue;
            }
            boolean tierEquals = Objects.equals(StringUtils.trimToNull(row.getModelTier()),
                    StringUtils.trimToNull(currentTier));
            if (!tierEquals) {
                continue;
            }
            sameTier = true;
            if (Objects.equals(StringUtils.trimToNull(row.getPlanFormat()),
                    StringUtils.trimToNull(currentFormat))) {
                return DIGEST_CHANGED;
            }
        }
        return sameTier ? FORMAT_CHANGED : TIER_CHANGED;
    }
}
