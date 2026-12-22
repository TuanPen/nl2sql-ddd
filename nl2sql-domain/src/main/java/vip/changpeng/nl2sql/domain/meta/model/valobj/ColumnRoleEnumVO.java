package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;

/** 列角色。 */
@Getter
@AllArgsConstructor
public enum ColumnRoleEnumVO {

    ID("ID", "主键", false),
    FK("FK", "外键", false),
    MEASURE("MEASURE", "度量", false),
    DIM("DIM", "维度", true),
    ENUM("ENUM", "枚举", true),
    TIME("TIME", "时间", true);

    private final String code;
    private final String info;

    /** 是否展开进 prompt 供模型选择。 */
    private final boolean promptVisible;

    public static ColumnRoleEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> StringUtils.equals(item.code, code))
                .findFirst()
                .orElse(null);
    }
}
