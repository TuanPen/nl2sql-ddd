package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 时间粒度。 */
@Getter
@AllArgsConstructor
public enum TimeGrainEnumVO {

    DAY("DAY", "日"),
    WEEK("WEEK", "周"),
    MONTH("MONTH", "月"),
    QUARTER("QUARTER", "季"),
    YEAR("YEAR", "年");

    private final String code;
    private final String info;

    public static TimeGrainEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String v = code.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.code.equals(v))
                .findFirst()
                .orElse(null);
    }

    /** 全部可用粒度，用于校验失败时给模型/用户列清单。 */
    public static String allCodes() {
        return Arrays.stream(values()).map(TimeGrainEnumVO::getCode).toList().toString();
    }

    /** 一年包含多少个当前粒度：同比回退期数。 */
    public int periodsPerYear() {
        return switch (this) {
            case DAY -> 365;
            case WEEK -> 52;
            case MONTH -> 12;
            case QUARTER -> 4;
            case YEAR -> 1;
        };
    }
}
