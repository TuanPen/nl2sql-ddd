package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

/** 后置算子引用：对指标的聚合结果再算一步。 */
@Data
public class PostRefVO {

    /** 算子名，取值见 PostOpEnumVO */
    private String op;

    /** 源指标 code。 */
    private String of;

    public PostRefVO() {
    }

    public PostRefVO(String op, String of) {
        setOp(op);
        setOf(of);
    }

    public void setOp(String op) {
        this.op = StringUtils.trimToNull(op);
    }

    public void setOf(String of) {
        this.of = StringUtils.trimToNull(of);
    }

    /** 解析成枚举；不认识返回 null，不抛异常。 */
    public PostOpEnumVO opEnum() {
        return PostOpEnumVO.getByCode(op);
    }
}
