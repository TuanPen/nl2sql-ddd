package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DateExprVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;

import java.time.LocalDate;
import java.util.Optional;

/** 时间范围校验：字段必须是时间列，端点必须是可解析且有序的日期。 */
@Service
@Order(40)
public class TimeRangeFilter implements IIrValidateFilter {

    private static final String LOCATION = "timeRange";

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        TimeRangeVO range = context.getIr().getTimeRange();
        if (range == null || range.unbounded()) {
            return;
        }

        String field = StringUtils.trimToNull(range.getField());
        if (field == null) {
            Optional<String> fallback = defaultTimeColumn(context);
            if (fallback.isEmpty()) {
                context.error(LOCATION + ".field", "给了时间范围但没指明时间列，语义层也没有可用时间列", null);
                return;
            }
            field = fallback.get();
            range.setField(field);
            context.log("时间列缺省，补为 " + field);
        }

        Optional<MetaColumnEntity> column = context.resolveColumn(field);
        if (column.isEmpty()) {
            context.error(LOCATION + ".field", "时间列「" + field + "」不存在", null);
            return;
        }
        if (ColumnRoleEnumVO.TIME != column.get().getRole()) {
            context.error(LOCATION + ".field", "字段「" + field + "」不是时间列", null);
            return;
        }

        String from = normalize(context, range.getFrom(), false, "from");
        String to = normalize(context, range.getTo(), true, "to");
        range.setFrom(from);
        range.setTo(to);

        if (from != null && to != null && LocalDate.parse(from).isAfter(LocalDate.parse(to))) {
            context.error(LOCATION, "开始时间 " + from + " 晚于结束时间 " + to, null);
        }
    }

    /** 归一单个端点；解析不了就报错并把该端点清空，避免把脏值带进 SQL。 */
    private String normalize(IrValidateContext context, String raw, boolean endOfPeriod, String bound) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        DateExprVO parsed = DateExprVO.parse(raw, endOfPeriod);
        if (parsed == null || !parsed.resolved()) {
            context.error(LOCATION + "." + bound, "无法识别的时间「" + raw + "」",
                    "请使用 2026-03 或 2026-03-15 这类明确日期");
            return null;
        }
        return parsed.getIsoDate();
    }

    /** 默认时间列：先看第一个指标声明的默认时间列，再看依赖表里的第一个 TIME 列。 */
    private Optional<String> defaultTimeColumn(IrValidateContext context) {
        if (context.getModel() == null) {
            return Optional.empty();
        }
        if (context.getIr().getMetrics().size() > 0) {
            String code = context.getIr().getMetrics().get(0).getCode();
            Optional<String> declared = context.getModel().findMetric(code)
                    .map(metric -> metric.getDefaultTimeCol())
                    .filter(StringUtils::isNotBlank);
            if (declared.isPresent()) {
                return declared;
            }
        }
        return context.getModel().getTables().stream()
                .filter(MetaTableEntity::isQueryable)
                .flatMap(table -> table.getColumns().stream())
                .filter(column -> ColumnRoleEnumVO.TIME == column.getRole())
                .map(MetaColumnEntity::qualifiedName)
                .findFirst();
    }
}
