package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 表关联类型。 */
@Getter
@AllArgsConstructor
public enum RelationTypeEnumVO {

    MANY_TO_ONE("MANY_TO_ONE", "多对一"),
    ONE_TO_MANY("ONE_TO_MANY", "一对多"),
    ONE_TO_ONE("ONE_TO_ONE", "一对一");

    private final String code;
    private final String info;

    public static RelationTypeEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(MANY_TO_ONE);
    }
}
