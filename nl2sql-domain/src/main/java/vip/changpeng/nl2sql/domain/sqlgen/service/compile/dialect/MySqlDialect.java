package vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO;

import java.util.LinkedHashMap;
import java.util.Map;

/** MySQL 方言。 */
public class MySqlDialect implements ISqlDialect {

    private final Map<String, String> unsupported = new LinkedHashMap<>();

    public MySqlDialect() {
        unsupported.put("TO_DATE", "MySQL 没有 TO_DATE：日期直接写 '2025-11-03'，"
                + "或 STR_TO_DATE('2025-11-03','%Y-%m-%d')");
        unsupported.put("TO_CHAR", "用 DATE_FORMAT(col, '%Y-%m')");
        unsupported.put("TO_NUMBER", "用 CAST(x AS DECIMAL(18,2))");
        unsupported.put("DATE_TRUNC", "取月初用 DATE_FORMAT(col, '%Y-%m-01')，按天用 DATE(col)");
        unsupported.put("DATE_PART", "用 YEAR(col) / MONTH(col) / DAY(col)");
        unsupported.put("STRFTIME", "用 DATE_FORMAT(col, '%Y-%m')");
        unsupported.put("BOOL_AND", "用 MIN(x) 或 SUM(CASE WHEN 条件 THEN 1 ELSE 0 END)");
        unsupported.put("BOOL_OR", "用 MAX(x) 或 SUM(CASE WHEN 条件 THEN 1 ELSE 0 END)");
        unsupported.put("ARRAY_AGG", "用 GROUP_CONCAT(col)");
        unsupported.put("STRING_AGG", "用 GROUP_CONCAT(col SEPARATOR ',')");
        unsupported.put("PERCENTILE_CONT", "MySQL 没有百分位聚合，用「子查询排序 + LIMIT 1 OFFSET n」近似");
        unsupported.put("PERCENTILE_DISC", "MySQL 没有百分位聚合，用「子查询排序 + LIMIT 1 OFFSET n」近似");
        unsupported.put("MEDIAN", "MySQL 没有 MEDIAN 聚合，用「子查询排序 + LIMIT 1 OFFSET n」近似");
    }

    @Override
    public SqlDialectEnumVO dialect() {
        return SqlDialectEnumVO.MYSQL;
    }

    @Override
    public String timeExpr(TimeGrainEnumVO grain, String field) {
        if (grain == null) {
            return field;
        }
        return switch (grain) {
            case DAY -> "DATE_FORMAT(" + field + ", '%Y-%m-%d')";
            case WEEK -> "DATE_FORMAT(" + field + ", '%x-W%v')";
            case MONTH -> "DATE_FORMAT(" + field + ", '%Y-%m')";
            // YEAR()/QUARTER() 返回整数，CONCAT 自动转字符串，与 PG 的 CAST 结果一致
            case QUARTER -> "CONCAT(YEAR(" + field + "), '-Q', QUARTER(" + field + "))";
            case YEAR -> "DATE_FORMAT(" + field + ", '%Y')";
        };
    }

    @Override
    public String quote(String identifier) {
        return "`" + identifier + "`";
    }

    @Override
    public String limitClause(int limit) {
        return "LIMIT " + limit;
    }

    /** 产品名。 */
    @Override
    public String displayName() {
        return "MySQL";
    }

    @Override
    public Map<String, String> unsupportedFunctions() {
        return Map.copyOf(unsupported);
    }

    /** max_execution_time 单位毫秒，且 只对 SELECT 生效 ——正好符合只读场景。 */
    @Override
    public String sessionInitSql(long timeoutSeconds) {
        return "SET SESSION max_execution_time = " + (timeoutSeconds * 1000);
    }
}
