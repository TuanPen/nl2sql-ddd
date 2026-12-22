package vip.changpeng.nl2sql.domain.tenant.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 租户状态值对象。 */
@Getter
@AllArgsConstructor
public enum TenantStatusEnumVO {

    NORMAL("0", "正常"),
    DISABLED("1", "停用");

    private final String code;
    private final String info;

    public static TenantStatusEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(null);
    }
}
