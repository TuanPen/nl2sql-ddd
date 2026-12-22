package vip.changpeng.nl2sql.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 通用响应码。 */
@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("200", "成功"),
    PARAM_INVALID("400", "参数不合法"),
    UNAUTHORIZED("401", "未认证或凭证失效"),
    FORBIDDEN("403", "无权访问该资源"),
    NOT_FOUND("404", "资源不存在"),
    CONFLICT("409", "资源状态冲突"),
    SYSTEM_ERROR("500", "系统异常");

    private final String code;
    private final String info;

    public static ResponseCode getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(null);
    }
}
