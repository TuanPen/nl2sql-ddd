package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** 维度解析：字段必须真实存在，粒度与分档必须与列类型匹配。 */
@Service
@Order(20)
public class DimensionResolveFilter implements IIrValidateFilter {

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        List<DimensionVO> dimensions = context.getIr().getDimensions();

        if (dimensions.isEmpty()) {
            if (context.getIr().listing()) {
                context.error("dimensions", "列表模式必须至少给一个维度", null);
            } else {
                context.log("无分组维度：全局聚合");
            }
            return;
        }

        for (int i = 0; i < dimensions.size(); i++) {
            resolveOne(context, dimensions.get(i), i);
        }
    }

    private void resolveOne(IrValidateContext context, DimensionVO dim, int index) {
        String location = "dimensions[" + index + "]";
        String field = StringUtils.trimToNull(dim.getField());
        if (field == null) {
            context.error(location, "维度字段为空", null);
            return;
        }

        Optional<MetaColumnEntity> columnOpt = context.resolveColumn(field);
        if (columnOpt.isEmpty()) {
            Optional<MetaColumnEntity> bare = context.resolveBareColumn(field);
            if (bare.isEmpty()) {
                context.error(location, "字段「" + field + "」不存在或归属不唯一",
                        context.availableColumnsHint(field));
                return;
            }
            field = bare.get().qualifiedName();
            dim.setField(field);
            context.log("维度「" + Identifiers.columnPart(field) + "」补全为 " + field);
            columnOpt = bare;
        }

        MetaColumnEntity column = columnOpt.get();
        MetaTableEntity owner = context.getModel() == null ? null
                : context.getModel().findTable(column.getTableName()).orElse(null);
        if (column.isSensitive(owner)) {
            context.error(location, "字段「" + field + "」是敏感列，不能作为分组维度", null);
            return;
        }

        if (isKeyRole(column)) {
            expandForeignKey(context, dim, column, location);
            return;
        }

        // 编码列自动换成名称列（2026-12-10 加）。
        Optional<MetaColumnEntity> readable = readableSibling(context, column);
        if (readable.isPresent()) {
            MetaColumnEntity name = readable.get();
            context.log("维度「" + column.getName() + "」是编码列，已换成名称列「"
                    + name.getName() + "」");
            dim.setField(name.qualifiedName());
            validateGrain(context, dim, name, location);
            validateBucket(context, dim, name, location);
            return;
        }

        validateGrain(context, dim, column, location);
        validateBucket(context, dim, column, location);
    }

    /** 找到同一张表里与这个编码列对应的名称列（category_code → category_name）。 */
    private Optional<MetaColumnEntity> readableSibling(IrValidateContext context, MetaColumnEntity column) {
        String name = column.getName() == null ? "" : column.getName().toLowerCase(java.util.Locale.ROOT);
        if (!name.endsWith("_code") || context.getModel() == null) {
            return Optional.empty();
        }
        String stem = name.substring(0, name.length() - "_code".length());
        if (stem.isEmpty()) {
            return Optional.empty();
        }
        return context.getModel().findTable(column.getTableName())
                .flatMap(table -> table.getColumns() == null ? Optional.empty()
                        : table.getColumns().stream()
                        .filter(c -> (stem + "_name").equalsIgnoreCase(c.getName()))
                        .findFirst());
    }

    private boolean isKeyRole(MetaColumnEntity column) {
        return ColumnRoleEnumVO.ID == column.getRole() || ColumnRoleEnumVO.FK == column.getRole();
    }

    /** 外键维度展开为被引用表的名称列。 */
    private void expandForeignKey(IrValidateContext context, DimensionVO dim,
                                  MetaColumnEntity column, String location) {
        if (context.getModel() == null) {
            context.error(location, "无法解析外键维度", null);
            return;
        }
        List<String> targets = context.getModel().getRelations().stream()
                .filter(relation -> column.getTableName().equalsIgnoreCase(relation.getLeftTable())
                        && column.getName().equalsIgnoreCase(relation.getLeftColumn()))
                .map(relation -> relation.getRightTable())
                .toList();

        for (String target : targets) {
            Optional<MetaTableEntity> table = context.getModel().findTable(target);
            if (table.isEmpty()) {
                continue;
            }
            Optional<MetaColumnEntity> display = displayColumnOf(table.get());
            if (display.isEmpty()) {
                continue;
            }
            String expanded = display.get().qualifiedName();
            context.warn(location, "维度「" + Identifiers.columnPart(column.getName())
                    + "」是外键，已改为按「" + display.get().getBizName() + "」分组",
                    "如需按编码分组，请在语义层为业务列配置业务名");
            dim.setField(expanded);
            return;
        }
        context.error(location, "字段「" + column.getName() + "」是主键/外键，没有可读的名称列",
                "请改用带业务含义的维度列");
    }

    /** 名称列启发式：优先业务名含"名称/名字/name"的维度列或枚举列。 */
    private Optional<MetaColumnEntity> displayColumnOf(MetaTableEntity table) {
        List<MetaColumnEntity> candidates = table.promptVisibleColumns().stream()
                .filter(column -> ColumnRoleEnumVO.DIM == column.getRole()
                        || ColumnRoleEnumVO.ENUM == column.getRole())
                .toList();
        for (MetaColumnEntity column : candidates) {
            String biz = StringUtils.defaultString(column.getBizName()).toLowerCase(Locale.ROOT);
            String name = StringUtils.defaultString(column.getName()).toLowerCase(Locale.ROOT);
            if (biz.contains("名称") || biz.contains("名字") || name.contains("name")
                    || name.endsWith("_title")) {
                return Optional.of(column);
            }
        }
        return candidates.stream().findFirst();
    }

    private void validateGrain(IrValidateContext context, DimensionVO dim,
                               MetaColumnEntity column, String location) {
        if (dim.getGrain() == null) {
            return;
        }
        if (!dim.grainValid()) {
            context.error(location + ".grain", "不支持的时间粒度「" + dim.getGrain() + "」",
                    "可用粒度: " + vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO.allCodes());
            dim.setGrain(null);
            return;
        }
        if (ColumnRoleEnumVO.TIME != column.getRole()) {
            context.error(location + ".grain", "字段「" + column.getName() + "」不是时间列，不能按时间截断", null);
            dim.setGrain(null);
        }
    }

    private void validateBucket(IrValidateContext context, DimensionVO dim,
                                MetaColumnEntity column, String location) {
        if (!dim.bucketized()) {
            return;
        }
        if (!isNumeric(column.getDataType())) {
            context.error(location + ".bucket", "字段「" + column.getName() + "」不是数值列，不能分档", null);
            dim.setBucket(null);
            return;
        }
        List<BigDecimal> bucket = dim.getBucket();
        if (bucket.size() < 2) {
            context.error(location + ".bucket", "分档至少要两个边界", null);
            dim.setBucket(null);
            return;
        }
        for (int i = 1; i < bucket.size(); i++) {
            if (bucket.get(i - 1).compareTo(bucket.get(i)) >= 0) {
                context.error(location + ".bucket", "分档边界必须严格递增", "请检查 " + bucket.get(i - 1)
                        + " 与 " + bucket.get(i) + " 的顺序");
                dim.setBucket(null);
                return;
            }
        }
    }

    private boolean isNumeric(String dataType) {
        if (StringUtils.isBlank(dataType)) {
            return false;
        }
        String type = dataType.toUpperCase(Locale.ROOT);
        return type.contains("INT") || type.contains("NUMERIC") || type.contains("DECIMAL")
                || type.contains("DOUBLE") || type.contains("FLOAT") || type.contains("REAL")
                || type.contains("NUMBER");
    }
}
