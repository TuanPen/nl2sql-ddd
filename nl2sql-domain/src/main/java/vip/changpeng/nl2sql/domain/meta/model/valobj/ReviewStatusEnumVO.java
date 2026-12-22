package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 元数据确认状态。 */
@Getter
@AllArgsConstructor
public enum ReviewStatusEnumVO {

    DRAFT("draft", "草稿"),
    CONFIRMED("confirmed", "已确认");

    private final String code;
    private final String info;

    public static ReviewStatusEnumVO fromReviewed(boolean reviewed) {
        return reviewed ? CONFIRMED : DRAFT;
    }

    public boolean isConfirmed() {
        return CONFIRMED == this;
    }

    public static ReviewStatusEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(DRAFT);
    }
}
