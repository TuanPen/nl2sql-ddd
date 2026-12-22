package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 本次执行的覆盖项。 */
@Getter
@Builder
public class QueryOptionsVO {

    /** 覆盖数据源的行数上限；null 用数据源配置 */
    private final Integer maxRows;

    /** 覆盖数据源的查询超时（秒）；null 用数据源配置 */
    private final Integer queryTimeoutSeconds;

    public static QueryOptionsVO defaults() {
        return QueryOptionsVO.builder().build();
    }

    public int maxRowsOr(int fallback) {
        return maxRows == null || maxRows <= 0 ? fallback : maxRows;
    }

    public int queryTimeoutSecondsOr(int fallback) {
        return queryTimeoutSeconds == null || queryTimeoutSeconds <= 0 ? fallback : queryTimeoutSeconds;
    }
}
