package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 过滤条件的比较运算符。 */
@Getter
@AllArgsConstructor
public enum FilterOpEnumVO {

    EQ("EQ", "=", Shape.SCALAR, "等于"),
    NE("NE", "<>", Shape.SCALAR, "不等于"),
    GT("GT", ">", Shape.SCALAR, "大于"),
    GTE("GTE", ">=", Shape.SCALAR, "大于等于"),
    LT("LT", "<", Shape.SCALAR, "小于"),
    LTE("LTE", "<=", Shape.SCALAR, "小于等于"),
    IN("IN", null, Shape.LIST, "属于集合"),
    NOT_IN("NOT_IN", null, Shape.LIST, "不属于集合"),
    LIKE("LIKE", null, Shape.SCALAR, "模糊匹配"),
    BETWEEN("BETWEEN", null, Shape.RANGE, "闭区间"),
    IS_NULL("IS_NULL", null, Shape.NONE, "为空"),
    IS_NOT_NULL("IS_NOT_NULL", null, Shape.NONE, "不为空");

    /** 运算形态，编译器按形态选拼装分支 */
    public enum Shape {
        /** 一个操作数 */
        SCALAR,
        /** 值列表 */
        LIST,
        /** 两个操作数（下限、上限） */
        RANGE,
        /** 无操作数 */
        NONE
    }

    private final String code;
    private final String symbol;
    private final Shape shape;
    private final String info;

    public static FilterOpEnumVO getByCode(String code) {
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
        return Arrays.stream(values()).map(FilterOpEnumVO::getCode).toList().toString();
    }

    /** 是否需要值列表；校验层据此判"IN 没给值"这类缺参。 */
    public boolean needsValues() {
        return shape == Shape.SCALAR || shape == Shape.LIST || shape == Shape.RANGE;
    }

    /** 期望的操作数个数；{@link #NONE} 返回 0。 */
    public int requiredValueCount() {
        return switch (shape) {
            case NONE -> 0;
            case RANGE -> 2;
            case SCALAR, LIST -> 1;
        };
    }
}
