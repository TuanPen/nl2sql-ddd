package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 过滤条件校验：WHERE 字段必须是真实列，HAVING 只能引用指标输出列。 */
@Service
@Order(30)
public class FilterConditionFilter implements IIrValidateFilter {

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        validateWhere(context);
        validateHaving(context);
    }

    private void validateWhere(IrValidateContext context) {
        List<FilterVO> filters = context.getIr().getFilters();
        for (int i = 0; i < filters.size(); i++) {
            FilterVO filter = filters.get(i);
            String location = "filters[" + i + "]";
            String field = StringUtils.trimToNull(filter.getField());
            if (field == null) {
                context.error(location, "过滤字段为空", null);
                continue;
            }
            MetaColumnEntity column = resolveColumnOf(context, filter, field, location);
            if (column == null) {
                continue;
            }
            translateEnumValues(context, filter, column, location);
            checkOperator(context, filter, location);
        }
    }

    /** 解析过滤字段，并顺手把裸列名补成全限定名。 */
    private MetaColumnEntity resolveColumnOf(IrValidateContext context, FilterVO filter,
                                             String field, String location) {
        Optional<MetaColumnEntity> resolved = context.resolveColumn(field);
        if (resolved.isPresent()) {
            return resolved.get();
        }
        Optional<MetaColumnEntity> bare = context.resolveBareColumn(field);
        if (bare.isEmpty()) {
            context.error(location, "过滤字段「" + field + "」不存在", context.availableColumnsHint(field));
            return null;
        }
        filter.setField(bare.get().qualifiedName());
        return bare.get();
    }

    /** 枚举取值翻译：把模型给的中文标签换成库里的编码。 */
    private void translateEnumValues(IrValidateContext context, FilterVO filter,
                                     MetaColumnEntity column, String location) {
        Map<String, String> options = column.getOptions();
        if (options == null || options.isEmpty() || filter.getValues().isEmpty()) {
            return;
        }
        List<String> translated = new ArrayList<>(filter.getValues().size());
        for (String value : filter.getValues()) {
            String code = toCode(value, options);
            if (code == null) {
                context.error(location + ".values",
                        "字段「" + column.qualifiedName() + "」没有取值「" + value + "」",
                        "可用取值: " + describeOptions(options));
                return;
            }
            translated.add(code);
        }
        filter.setValues(translated);
    }

    /** 单个取值转编码：已经是编码就原样，是标签就换，都不是返回 null。 */
    private String toCode(String value, Map<String, String> options) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (options.containsKey(trimmed)) {
            return trimmed;
        }
        for (Map.Entry<String, String> entry : options.entrySet()) {
            if (trimmed.equals(entry.getValue())) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** 给自愈看的可执行清单：只给编码会看不懂，只给标签又不知道写什么 */
    private String describeOptions(Map<String, String> options) {
        StringBuilder sb = new StringBuilder();
        options.forEach((code, label) -> {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(code).append('=').append(label);
        });
        return sb.toString();
    }

    private void validateHaving(IrValidateContext context) {
        List<FilterVO> having = context.getIr().getHaving();
        for (int i = 0; i < having.size(); i++) {
            FilterVO filter = having.get(i);
            String location = "having[" + i + "]";
            String field = StringUtils.trimToNull(filter.getField());
            if (field == null) {
                context.error(location, "HAVING 字段为空", null);
                continue;
            }
            MetricRefVO ref = context.getIr().metricRef(field);
            if (ref == null) {
                context.error(location, "HAVING 引用了不存在的指标「" + field + "」",
                        "HAVING 只能引用指标输出列: " + context.getIr().metricOutputNames());
                continue;
            }
            filter.setField(ref.outputName());
            checkOperator(context, filter, location);
        }
    }

    /** 运算符合法性 + 值个数。 */
    private void checkOperator(IrValidateContext context, FilterVO filter, String location) {
        FilterOpEnumVO op = filter.opEnum();
        if (op == null) {
            context.error(location + ".op", "不支持的运算符「" + filter.getOp() + "」",
                    "可用运算符: " + FilterOpEnumVO.allCodes());
            return;
        }
        int expected = op.requiredValueCount();
        int actual = filter.getValues().size();

        if (op.getShape() == FilterOpEnumVO.Shape.NONE) {
            if (actual > 0) {
                context.warn(location + ".values", op.getInfo() + " 不需要比较值，多余的值已忽略", null);
                filter.setValues(List.of());
            }
            return;
        }
        if (op.getShape() == FilterOpEnumVO.Shape.LIST) {
            if (actual == 0) {
                context.error(location + ".values", op.getInfo() + " 至少需要一个值", null);
            }
            return;
        }
        if (actual != expected) {
            context.error(location + ".values", op.getInfo() + " 需要 " + expected + " 个值，实际 " + actual + " 个",
                    null);
        }
    }
}
