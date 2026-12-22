package vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.ISqlDialect;

import java.math.BigDecimal;

/** 维度 SQL 表达式构建器。 */
public class DimensionExpressionBuilder {

    private final ISqlDialect dialect;

    public DimensionExpressionBuilder(ISqlDialect dialect) {
        this.dialect = dialect;
    }

    /** 维度的分组表达式。 */
    public String expression(DimensionVO dim) {
        if (dim.bucketized()) {
            return bucketExpression(dim);
        }
        return dim.getGrain() == null
                ? dim.getField()
                : dialect.timeExpr(dim.grainEnum(), dim.getField());
    }

    /** 分档：CASE WHEN col < 50000 THEN '<50000' … ELSE '>=150000' END。 */
    private String bucketExpression(DimensionVO dim) {
        StringBuilder sql = new StringBuilder("CASE WHEN ").append(dim.getField()).append(" IS NULL THEN NULL");
        String previous = null;
        for (BigDecimal edge : dim.getBucket()) {
            String value = edge.toPlainString();
            String label = previous == null ? "<" + value : previous + "-" + value;
            sql.append(" WHEN ").append(dim.getField()).append(" < ").append(value)
                    .append(" THEN '").append(label).append('\'');
            previous = value;
        }
        sql.append(" ELSE '>=").append(previous).append("' END");
        return sql.toString();
    }
}
