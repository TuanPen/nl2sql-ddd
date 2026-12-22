package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 排序方向。 */
@Getter
public enum OrderDirectionEnumVO {

    ASC("ASC", "升序"),
    DESC("DESC", "降序");

    private final String code;
    private final String info;

    OrderDirectionEnumVO(String code, String info) {
        this.code = code;
        this.info = info;
    }

    public static OrderDirectionEnumVO getByCode(String code) {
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
        return Arrays.stream(values()).map(OrderDirectionEnumVO::getCode).toList().toString();
    }
}
