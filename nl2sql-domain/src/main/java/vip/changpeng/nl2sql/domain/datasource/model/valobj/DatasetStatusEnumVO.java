package vip.changpeng.nl2sql.domain.datasource.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Locale;

/** 数据集状态。 */
@Getter
@AllArgsConstructor
public enum DatasetStatusEnumVO {

    /** 可用 */
    ACTIVE("active", "可用"),

    /** 停用：元数据与历史保留，但不再接受问答 */
    DISABLED("disabled", "已停用"),

    ;

    private final String code;

    private final String info;

    public static DatasetStatusEnumVO of(String code) {
        if (code == null) {
            return DISABLED;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (DatasetStatusEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return DISABLED;
    }

    public boolean usable() {
        return ACTIVE == this;
    }
}
