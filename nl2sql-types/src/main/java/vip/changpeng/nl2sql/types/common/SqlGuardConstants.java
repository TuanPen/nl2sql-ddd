package vip.changpeng.nl2sql.types.common;

import java.util.List;
import java.util.Set;

/** SQL 安全网关的默认阈值与保留名。 */
public final class SqlGuardConstants {

    /** 模型直写 SQL 的最大长度；超过直接拒，连解析都不做 */
    public static final int MAX_SQL_LENGTH = 20000;

    /** 子查询最大嵌套层数 */
    public static final int MAX_SUBQUERY_DEPTH = 3;

    /** 未声明行数上限时追加的 LIMIT */
    public static final int DEFAULT_ROW_LIMIT = 200;

    /** 被解析成标识符、但不是列的保留名。 */
    public static final Set<String> NON_COLUMN_IDENTIFIERS = Set.of(
            "current_date", "current_time", "current_timestamp",
            "localtime", "localtimestamp", "current_user", "session_user", "system_user");

    /** 通道 B 的默认函数白名单。 */
    public static final List<String> DEFAULT_ALLOWED_FUNCTIONS = List.of(
            // 聚合
            "SUM", "COUNT", "AVG", "MIN", "MAX",
            // 数学
            "ABS", "CEIL", "CEILING", "FLOOR", "ROUND", "TRUNC", "MOD", "POWER", "SQRT", "SIGN",
            // 字符串
            "LOWER", "UPPER", "TRIM", "LTRIM", "RTRIM", "SUBSTR", "SUBSTRING", "LENGTH",
            "REPLACE", "CONCAT", "COALESCE", "NULLIF", "CAST",
            // 日期
            "TO_CHAR", "TO_DATE", "DATE_FORMAT", "STR_TO_DATE", "DATE_TRUNC", "DATE_PART",
            "EXTRACT", "DATE", "YEAR", "QUARTER", "MONTH", "DAY", "HOUR", "MINUTE", "SECOND",
            // 窗口
            "ROW_NUMBER", "RANK", "DENSE_RANK", "LAG", "LEAD", "FIRST_VALUE", "LAST_VALUE",
            "NTILE", "SUM_OVER", "PERCENT_RANK", "CUME_DIST",
            // 条件
            "IF", "IFNULL", "GREATEST", "LEAST",
            // 字符串聚合
            "STRING_AGG", "GROUP_CONCAT", "ARRAY_AGG");

    private SqlGuardConstants() {
    }
}
