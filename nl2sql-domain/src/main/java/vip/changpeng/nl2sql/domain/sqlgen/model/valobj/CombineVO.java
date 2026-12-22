package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

/** 复合计划的合并方式。 */
@Data
public class CombineVO {

    /** 合并方式，取值见 CombineOpEnumVO。 */
    private String op;

    /** plans 下标，作分子。 */
    private int numerator;

    /** plans 下标，作分母。 */
    private int denominator;

    /** 结果列名。 */
    private String name;

    public CombineVO() {
    }

    public CombineVO(String op, int numerator, int denominator, String name) {
        setOp(op);
        this.numerator = numerator;
        this.denominator = denominator;
        setName(name);
    }

    /** null 保持 null：没给与给了空不是一回事，校验层要能区分。 */
    public void setOp(String op) {
        this.op = op == null ? null : op.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /** 空白一律存成 null：结果列名要么是能用的标识符，要么没有。 */
    public void setName(String name) {
        this.name = StringUtils.trimToNull(name);
    }

    public CombineOpEnumVO opEnum() {
        return CombineOpEnumVO.getByCode(op);
    }
}
