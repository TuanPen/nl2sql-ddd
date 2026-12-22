package vip.changpeng.nl2sql.domain.meta.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.validate.IMetaValidateFilter;

import java.util.List;

/** 指标自检：表达式、依赖表、默认时间列、口径描述。 */
@Service
@Order(30)
public class MetricDefinitionFilter implements IMetaValidateFilter {

    @Override
    public void validate(SemanticModelAggregate model, MetaValidateResultVO result) {
        for (MetaMetricEntity metric : model.getMetrics()) {
            String target = "metric:" + metric.getCode();

            if (StringUtils.isBlank(metric.getExpr())) {
                result.add(MetaValidateIssueVO.error(target, "缺少聚合表达式，无法编译"));
            }

            List<String> requires = metric.getRequires();
            if (requires == null || requires.isEmpty()) {
                result.add(MetaValidateIssueVO.warn(target, "未声明依赖表，召回范围无法收敛"));
            } else {
                for (String tableName : requires) {
                    if (model.findTable(tableName).isEmpty()) {
                        result.add(MetaValidateIssueVO.error(target, "依赖的表不存在：" + tableName));
                    }
                }
            }

            if (metric.hasDefaultTimeColumn() && !hasTimeColumn(model, requires, metric.getDefaultTimeCol())) {
                result.add(MetaValidateIssueVO.error(target,
                        "默认时间列 " + metric.getDefaultTimeCol() + " 不存在或角色不是 TIME"));
            }

            if (!metric.getCaliber().hasPublicText()) {
                result.add(MetaValidateIssueVO.warn(target, "缺少人话口径，回答只能复述兜底话术"));
            }
        }
    }

    private boolean hasTimeColumn(SemanticModelAggregate model, List<String> tables, String columnName) {
        if (tables == null || tables.isEmpty()) {
            return false;
        }
        return tables.stream()
                .flatMap(table -> model.findColumn(table, columnName).stream())
                .anyMatch(column -> ColumnRoleEnumVO.TIME == column.getRole());
    }
}
