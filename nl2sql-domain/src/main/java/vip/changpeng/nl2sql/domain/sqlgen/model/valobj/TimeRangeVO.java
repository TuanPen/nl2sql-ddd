package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;

/** 时间范围：时间列 + 左右闭区间（ISO 文本，由编译器转成 timestamp）。 */
@Data
public class TimeRangeVO {

    /** 时间列名，支持全限定写法。 */
    private String field;

    /** 起始时间（含），ISO 文本；为空表示左开。 */
    private String from;

    /** 结束时间（含），ISO 文本；为空表示右开。 */
    private String to;

    public TimeRangeVO() {
    }

    public TimeRangeVO(String field, String from, String to) {
        this.field = field;
        this.from = from;
        this.to = to;
    }

    /** 两端都没给，等于没有时间约束。 */
    public boolean unbounded() {
        return from == null && to == null;
    }
}
