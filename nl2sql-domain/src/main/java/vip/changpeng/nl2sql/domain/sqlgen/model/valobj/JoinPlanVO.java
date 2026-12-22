package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Getter;

/** JOIN 推导结果。 */
@Getter
public class JoinPlanVO {

    /** 拼好的 JOIN 片段（每行以换行结束，可直接接在 FROM 之后） */
    private final String sql;

    /** 第一个造成行膨胀的表；没有则为 null */
    private final String fanOutTable;

    public JoinPlanVO(String sql, String fanOutTable) {
        this.sql = sql == null ? "" : sql;
        this.fanOutTable = fanOutTable;
    }

    public static JoinPlanVO empty() {
        return new JoinPlanVO("", null);
    }

    public boolean fanOut() {
        return fanOutTable != null;
    }
}
