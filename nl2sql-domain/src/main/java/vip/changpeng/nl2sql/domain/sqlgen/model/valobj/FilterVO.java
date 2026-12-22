package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Locale;

/** 过滤条件（WHERE 与 HAVING 共用）。 */
@Data
public class FilterVO {

    /** 被过滤的字段名；HAVING 里是 指标输出列名 ，不是物理列。 */
    private String field;

    /** 比较运算符，缺省 EQ。 */
    private String op;

    /** 比较值列表（IN 用多值）；空列表表示"没有值"，由校验层判定为非法。 */
    private List<String> values;

    public FilterVO() {
        this.op = FilterOpEnumVO.EQ.getCode();
        this.values = List.of();
    }

    public FilterVO(String field, String op, List<String> values) {
        this.field = field;
        setOp(op);
        setValues(values);
    }

    /** 缺省是 EQ 而不是 null：下游按 op 分支时不用再兜一次空值。 */
    public void setOp(String op) {
        this.op = StringUtils.isBlank(op)
                ? FilterOpEnumVO.EQ.getCode()
                : op.trim().toUpperCase(Locale.ROOT);
    }

    public void setValues(List<String> values) {
        this.values = values == null ? List.of() : List.copyOf(values);
    }

    /** 解析成枚举；不认识返回 null。 */
    public FilterOpEnumVO opEnum() {
        return FilterOpEnumVO.getByCode(op);
    }

    /** 单值便捷读取：没有值返回 null。 */
    public String firstValue() {
        return values.isEmpty() ? null : values.get(0);
    }
}
