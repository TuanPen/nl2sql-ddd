package vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO;

import java.util.LinkedHashMap;
import java.util.Map;

/** PostgreSQL 方言。 */
public class PostgresDialect implements ISqlDialect {

    private final Map<String, String> unsupported = new LinkedHashMap<>();

    public PostgresDialect() {
        unsupported.put("DATE_FORMAT", "用 TO_CHAR(col, 'YYYY-MM')");
        unsupported.put("STRFTIME", "用 TO_CHAR(col, 'YYYY-MM')");
        unsupported.put("IFNULL", "用 COALESCE(a, b)");
        unsupported.put("IF", "用 CASE WHEN 条件 THEN ... ELSE ... END");
        unsupported.put("DATE_ADD", "用 col + INTERVAL '1 day'");
        unsupported.put("DATE_SUB", "用 col - INTERVAL '1 day'");
        unsupported.put("DATEDIFF", "用 date2 - date1（PG 的 date 相减直接得天数）");
        unsupported.put("TIMESTAMPDIFF", "用 DATE_PART('day', a - b)");
        unsupported.put("GROUP_CONCAT", "用 STRING_AGG(col, ',')");
        unsupported.put("ANY_VALUE", "PG 没有 ANY_VALUE，用 MIN(col) 或 MAX(col)");
        unsupported.put("YEAR", "用 DATE_PART('year', col)");
        unsupported.put("QUARTER", "用 DATE_PART('quarter', col)");
        unsupported.put("MONTH", "用 DATE_PART('month', col)");
        unsupported.put("DAY", "用 DATE_PART('day', col)");
        unsupported.put("HOUR", "用 DATE_PART('hour', col)");
        unsupported.put("MINUTE", "用 DATE_PART('minute', col)");
        unsupported.put("MEDIAN", "PG 没有 MEDIAN 聚合，用 PERCENTILE_CONT(0.5)");
    }

    @Override
    public SqlDialectEnumVO dialect() {
        return SqlDialectEnumVO.PG;
    }

    @Override
    public String timeExpr(TimeGrainEnumVO grain, String field) {
        if (grain == null) {
            return field;
        }
        return switch (grain) {
            case DAY -> "to_char(" + field + ", 'YYYY-MM-DD')";
            case WEEK -> "to_char(" + field + ", 'IYYY-\"W\"IW')";
            case MONTH -> "to_char(" + field + ", 'YYYY-MM')";
            case QUARTER -> "CONCAT(CAST(EXTRACT(YEAR FROM " + field + ") AS INTEGER), '-Q',"
                    + " CAST(EXTRACT(QUARTER FROM " + field + ") AS INTEGER))";
            case YEAR -> "to_char(" + field + ", 'YYYY')";
        };
    }

    @Override
    public String quote(String identifier) {
        return "\"" + identifier + "\"";
    }

    @Override
    public String limitClause(int limit) {
        return "LIMIT " + limit;
    }

    @Override
    public String displayName() {
        return "PostgreSQL";
    }

    @Override
    public Map<String, String> unsupportedFunctions() {
        return Map.copyOf(unsupported);
    }

    /** statement_timeout 单位是毫秒，只作用于本会话。 */
    @Override
    public String sessionInitSql(long timeoutSeconds) {
        return "SET statement_timeout = " + (timeoutSeconds * 1000);
    }
}
