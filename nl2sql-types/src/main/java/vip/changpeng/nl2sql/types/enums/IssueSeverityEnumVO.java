package vip.changpeng.nl2sql.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 问题严重级别（跨域共享）。 */
@Getter
@AllArgsConstructor
public enum IssueSeverityEnumVO {

    ERROR("error", "错误"),
    WARN("warn", "警告");

    private final String code;
    private final String info;

    public static IssueSeverityEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(WARN);
    }
}
