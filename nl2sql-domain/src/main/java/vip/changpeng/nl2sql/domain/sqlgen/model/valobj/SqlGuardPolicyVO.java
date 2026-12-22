package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Builder;
import lombok.Data;
import vip.changpeng.nl2sql.types.common.SqlGuardConstants;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** SQL 安全网关的策略参数。 */
@Data
@Builder
public class SqlGuardPolicyVO {

    /** 未声明行数上限时追加的 LIMIT */
    @Builder.Default
    private int defaultRowLimit = SqlGuardConstants.DEFAULT_ROW_LIMIT;

    /** 允许的最大 SQL 长度（字符）；超长直接拒，不解析 */
    @Builder.Default
    private int maxSqlLength = SqlGuardConstants.MAX_SQL_LENGTH;

    /** 子查询最大嵌套层数 */
    @Builder.Default
    private int maxSubqueryDepth = SqlGuardConstants.MAX_SUBQUERY_DEPTH;

    /** 函数白名单（统一大写存放，比对时把入参也转大写） */
    @Builder.Default
    private Set<String> allowedFunctions = upper(SqlGuardConstants.DEFAULT_ALLOWED_FUNCTIONS);

    /** 保留的"看着像列但不是列"的标识符（统一小写存放） */
    @Builder.Default
    private Set<String> nonColumnIdentifiers = lower(SqlGuardConstants.NON_COLUMN_IDENTIFIERS);

    /** 默认策略，等价于直接 builder().build()，给调用方一个语义明确的入口。 */
    public static SqlGuardPolicyVO defaults() {
        return SqlGuardPolicyVO.builder().build();
    }

    /** 函数名统一大写：白名单比对只在一种形态下进行，避免 sum 被拒。 */
    public boolean functionAllowed(String function) {
        return function != null && allowedFunctions.contains(function.trim().toUpperCase(Locale.ROOT));
    }

    /** 保留名统一小写。 */
    public boolean nonColumn(String identifier) {
        return identifier != null && nonColumnIdentifiers.contains(identifier.toLowerCase(Locale.ROOT));
    }

    /** 有效行数上限。 */
    public int effectiveRowLimit() {
        return defaultRowLimit > 0 ? defaultRowLimit : SqlGuardConstants.DEFAULT_ROW_LIMIT;
    }

    public int effectiveMaxDepth() {
        return maxSubqueryDepth > 0 ? maxSubqueryDepth : SqlGuardConstants.MAX_SUBQUERY_DEPTH;
    }

    public int effectiveMaxSqlLength() {
        return maxSqlLength > 0 ? maxSqlLength : SqlGuardConstants.MAX_SQL_LENGTH;
    }

    private static Set<String> upper(Collection<String> source) {
        Set<String> out = new LinkedHashSet<>();
        source.forEach(item -> out.add(item.toUpperCase(Locale.ROOT)));
        return out;
    }

    private static Set<String> lower(Collection<String> source) {
        Set<String> out = new LinkedHashSet<>();
        source.forEach(item -> out.add(item.toLowerCase(Locale.ROOT)));
        return out;
    }
}
