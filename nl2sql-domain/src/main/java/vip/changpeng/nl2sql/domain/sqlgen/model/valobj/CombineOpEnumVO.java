package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 复合查询的合并方式。 */
@Getter
@AllArgsConstructor
public enum CombineOpEnumVO {

    DIV("DIV", "除法");

    private final String code;
    private final String info;

    public static CombineOpEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String v = code.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.code.equals(v))
                .findFirst()
                .orElse(null);
    }

    public static String allCodes() {
        return Arrays.stream(values()).map(CombineOpEnumVO::getCode).toList().toString();
    }
}
