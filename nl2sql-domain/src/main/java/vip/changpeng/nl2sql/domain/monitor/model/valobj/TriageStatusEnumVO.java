package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/** 问题队列的处理状态（落在 query_log.triage_status）。 */
@Getter
@AllArgsConstructor
public enum TriageStatusEnumVO {

    /** 新进队列，还没人看过 */
    NEW("NEW", "待处理"),

    /** 已确认是问题，还在处理 */
    ACKED("ACKED", "已确认"),

    /** 已修复 */
    FIXED("FIXED", "已修复"),

    /** 决定不处理（域外问题、一次性噪声） */
    IGNORED("IGNORED", "不处理");

    private final String code;

    private final String info;

    public static TriageStatusEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return NEW;
        }
        for (TriageStatusEnumVO value : values()) {
            if (value.code.equals(code.trim().toUpperCase(java.util.Locale.ROOT))) {
                return value;
            }
        }
        return NEW;
    }

    /** 严格解析入参：不认识就返回 null。 */
    public static TriageStatusEnumVO of(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(java.util.Locale.ROOT);
        for (TriageStatusEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }

    /** 人工流转是否允许。 */
    public boolean canTransitionTo(TriageStatusEnumVO target) {
        if (target == null || target == this) {
            return false;
        }
        return switch (this) {
            case NEW -> target == ACKED || target == FIXED || target == IGNORED;
            case ACKED -> target == FIXED || target == IGNORED;
            case FIXED, IGNORED -> false;
        };
    }

    /** 流转到本状态是否必须写理由（只有 IGNORED 需要） */
    public boolean requiresNote() {
        return this == IGNORED;
    }
}
