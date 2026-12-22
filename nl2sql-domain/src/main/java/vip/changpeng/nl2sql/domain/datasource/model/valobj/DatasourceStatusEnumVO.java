package vip.changpeng.nl2sql.domain.datasource.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Locale;

/** 数据源状态。 */
@Getter
@AllArgsConstructor
public enum DatasourceStatusEnumVO {

    /** 可用 */
    ACTIVE("active", "可用"),

    /** 停用：保留配置但不再执行任何查询 */
    DISABLED("disabled", "已停用"),

    ;

    private final String code;

    private final String info;

    public static DatasourceStatusEnumVO of(String code) {
        if (code == null) {
            return DISABLED;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (DatasourceStatusEnumVO value : values()) {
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
