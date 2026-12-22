package vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder;

import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 过滤条件 SQL 构建器（WHERE 与 HAVING 共用骨架）。 */
public class FilterExpressionBuilder {

    /** WHERE 条件；调用方负责拼 AND */
    public String where(FilterVO filter, ParamBag params) {
        FilterOpEnumVO op = requireOp(filter);
        String column = filter.getField();
        List<String> values = filter.getValues();

        return switch (op) {
            case EQ -> column + " = " + params.add(values.get(0));
            case NE -> "(" + column + " <> " + params.add(values.get(0)) + " OR " + column + " IS NULL)";
            case IN -> column + " IN (" + placeholders(values, params) + ")";
            case NOT_IN -> "(" + column + " NOT IN (" + placeholders(values, params) + ")"
                    + " OR " + column + " IS NULL)";
            case GT -> column + " > " + params.add(values.get(0));
            case GTE -> column + " >= " + params.add(values.get(0));
            case LT -> column + " < " + params.add(values.get(0));
            case LTE -> column + " <= " + params.add(values.get(0));
            case LIKE -> column + " LIKE " + params.add("%" + values.get(0) + "%");
            case BETWEEN -> column + " BETWEEN " + params.add(values.get(0))
                    + " AND " + params.add(values.get(1));
            case IS_NULL -> column + " IS NULL";
            case IS_NOT_NULL -> column + " IS NOT NULL";
        };
    }

    /** HAVING 条件；比较的是 聚合表达式本身 ，不能用输出别名 （PG 只允许在 ORDER BY 里用别名，MySQL 也不保证）。 */
    public String having(FilterVO filter, Map<String, String> exprByOut, ParamBag params) {
        String expression = exprByOut.get(filter.getField());
        if (expression == null) {
            // 校验层已拦过，这里是防御：静默忽略等于让用户以为筛选生效了
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "HAVING 引用了不存在的指标列: " + filter.getField(),
                    "HAVING 只能引用本次查询里的指标输出列");
        }
        FilterOpEnumVO op = requireOp(filter);
        List<String> values = filter.getValues();

        return switch (op) {
            case GT -> expression + " > " + params.add(number(values.get(0)));
            case GTE -> expression + " >= " + params.add(number(values.get(0)));
            case LT -> expression + " < " + params.add(number(values.get(0)));
            case LTE -> expression + " <= " + params.add(number(values.get(0)));
            case EQ -> expression + " = " + params.add(number(values.get(0)));
            case NE -> "(" + expression + " <> " + params.add(number(values.get(0)))
                    + " OR " + expression + " IS NULL)";
            case BETWEEN -> expression + " BETWEEN " + params.add(number(values.get(0)))
                    + " AND " + params.add(number(values.get(1)));
            default -> throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "HAVING 不支持运算符「" + op.getCode() + "」",
                    "HAVING 可用: GT / GTE / LT / LTE / EQ / NE / BETWEEN");
        };
    }

    private FilterOpEnumVO requireOp(FilterVO filter) {
        FilterOpEnumVO op = filter.opEnum();
        if (op == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "不支持的过滤运算符: " + filter.getOp(),
                    "可用运算符: " + FilterOpEnumVO.allCodes());
        }
        return op;
    }

    /** IN 列表：每个值单独占位，不拼字符串，也不依赖驱动对数组的展开能力 */
    private String placeholders(List<String> values, ParamBag params) {
        return values.stream().map(params::add).collect(Collectors.joining(","));
    }

    /** 阈值转 BigDecimal：字符串参数在 PG 上会被推断成 text，与 numeric 比较时依赖隐式转换。 */
    private Object number(String raw) {
        if (StringUtils.isBlank(raw)) {
            return raw;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (RuntimeException ignored) {
            return raw;
        }
    }

    /** 逐条拼接成 WHERE / HAVING 的多行片段。 */
    public String join(List<String> conditions, String keyword, String indent) {
        if (conditions.isEmpty()) {
            return "";
        }
        return keyword + " " + String.join("\n" + indent + "AND ", conditions) + "\n";
    }

    /** 便于调用方收集后再拼接，避免每个分支自己写 List。 */
    public static List<String> newConditionList() {
        return new ArrayList<>();
    }
}
