package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/** 中间表示：模型只能产出这个结构，不能产出 SQL。 */
@Data
public class QueryIRVO {

    /** 单指标 code（兼容字段）。 */
    private String metric;

    /** 多指标列表，顺序即 SELECT 顺序。 */
    private List<MetricRefVO> metrics;

    /** 分组维度。 */
    private List<DimensionVO> dimensions;

    /** WHERE 过滤条件。 */
    private List<FilterVO> filters;

    /** HAVING 过滤条件，引用的是指标输出列名（不是物理列）。 */
    private List<FilterVO> having;

    /** 时间范围。 */
    private TimeRangeVO timeRange;

    /** 排序方向：ASC / DESC。 */
    private String orderBy;

    /** 排序键是否取第一维时间列，默认按第一个指标值排序。 */
    private Boolean sortByTime;

    /** 返回行数上限。 */
    private Integer limit;

    /** 反序列化用：字段全部给空集合而不是 null，下游不必到处判空。 */
    public QueryIRVO() {
        this.metrics = List.of();
        this.dimensions = List.of();
        this.filters = List.of();
        this.having = List.of();
    }

    /** 全参构造：归一化全部委托给 setter，规则只有一份。 */
    public QueryIRVO(String metric, List<MetricRefVO> metrics, List<DimensionVO> dimensions,
                     List<FilterVO> filters, List<FilterVO> having, TimeRangeVO timeRange,
                     String orderBy, Boolean sortByTime, Integer limit) {
        this();
        this.metric = StringUtils.trimToNull(metric);
        this.metrics = normalizeMetrics(metrics, this.metric);
        this.metric = this.metrics.isEmpty() ? null : this.metrics.get(0).getCode();
        setDimensions(dimensions);
        setFilters(filters);
        setHaving(having);
        this.timeRange = timeRange;
        this.orderBy = orderBy;
        setSortByTime(sortByTime);
        this.limit = limit;
    }

    /** 单指标签名：调用点与评测用例不必改。 */
    public QueryIRVO(String metric, List<DimensionVO> dimensions, List<FilterVO> filters,
                     TimeRangeVO timeRange, String orderBy, Integer limit) {
        this(metric, null, dimensions, filters, null, timeRange, orderBy, null, limit);
    }

    /** 设置单指标 code。 */
    public void setMetric(String metric) {
        this.metric = StringUtils.trimToNull(metric);
        if (metrics == null || metrics.isEmpty()) {
            this.metrics = this.metric == null
                    ? List.of()
                    : List.of(new MetricRefVO(this.metric, null));
        } else {
            this.metric = metrics.get(0).getCode();
        }
    }

    /** 设置多指标列表；列表为空时按 {@link #metric} 兜底成一个元素（兼容老格式）。 */
    public void setMetrics(List<MetricRefVO> metrics) {
        this.metrics = normalizeMetrics(metrics, this.metric);
        this.metric = this.metrics.isEmpty() ? null : this.metrics.get(0).getCode();
    }

    public void setDimensions(List<DimensionVO> dimensions) {
        this.dimensions = dimensions == null ? List.of() : List.copyOf(dimensions);
    }

    public void setFilters(List<FilterVO> filters) {
        this.filters = filters == null ? List.of() : List.copyOf(filters);
    }

    public void setHaving(List<FilterVO> having) {
        this.having = having == null ? List.of() : List.copyOf(having);
    }

    /** false 与"没给"同义，统一存 null，序列化时自然省略。 */
    public void setSortByTime(Boolean sortByTime) {
        this.sortByTime = Boolean.TRUE.equals(sortByTime) ? Boolean.TRUE : null;
    }

    /** 排序键是否为时间列。 */
    public boolean timeSorted() {
        return Boolean.TRUE.equals(sortByTime);
    }

    /** 逐字段重建时必须带上全部字段。 */
    private static List<MetricRefVO> normalizeMetrics(List<MetricRefVO> metrics, String metric) {
        List<MetricRefVO> out = new ArrayList<>();
        if (metrics != null) {
            for (MetricRefVO item : metrics) {
                if (item == null || StringUtils.isBlank(item.getCode())) {
                    continue;
                }
                String code = item.getCode().trim();
                out.add(code.equals(item.getCode()) ? item
                        : new MetricRefVO(code, item.getAlias(), item.getRatioOf(), item.getPost()));
            }
        }
        if (out.isEmpty() && StringUtils.isNotBlank(metric)) {
            out.add(new MetricRefVO(metric.trim(), null));
        }
        return List.copyOf(out);
    }

    /** 列表模式：只列维度取值，不做聚合。 */
    public boolean listing() {
        return metrics.isEmpty();
    }

    /** 全部指标输出名（别名优先），顺序即 SELECT 顺序；编译器、表头、答案必须共用这一份。 */
    public List<String> metricOutputNames() {
        return metrics.stream().map(MetricRefVO::outputName).toList();
    }

    /** 取某个输出名对应的指标引用（HAVING / 排序用）；不存在返回 null。 */
    public MetricRefVO metricRef(String codeOrAlias) {
        if (codeOrAlias == null) {
            return null;
        }
        for (MetricRefVO item : metrics) {
            if (codeOrAlias.equalsIgnoreCase(item.outputName())
                    || codeOrAlias.equalsIgnoreCase(item.getCode())) {
                return item;
            }
        }
        return null;
    }

    /** 生效的排序键：sortByTime 为真且首维带粒度时取时间列，否则取第一个指标。 */
    public boolean sortsByTimeDimension() {
        return timeSorted() && !dimensions.isEmpty() && dimensions.get(0).getGrain() != null;
    }

    /** 可下钻的维度列（结果集别名）。 */
    /** 可以下钻的列（结果集别名）。 */
    public List<String> drillableColumns() {
        return dimensions.stream()
                .filter(item -> !item.bucketized())
                .filter(item -> {
                    TimeGrainEnumVO grain = item.grainEnum();
                    // 非时间维度（grain == null）可下钻 时间维度：只有还能再细一层才可下钻
                    return grain == null || grain != TimeGrainEnumVO.DAY
                            && grain != TimeGrainEnumVO.WEEK;
                })
                .map(DimensionVO::alias)
                .toList();
    }

    // 不可变拷贝 手工逐处 new 全参构造器的写法只要漏一个参数，确认卡/下钻之后的查询就会静默退化 （少指标、丢 HAVING、排序换回另一种）。

    public QueryIRVO withDimensions(List<DimensionVO> newDimensions) {
        return copy(metrics, newDimensions, filters, having, timeRange, orderBy);
    }

    /** 换成单一指标（确认卡"二选一"用）。 */
    public QueryIRVO withSingleMetric(String code) {
        String keptOutput = new MetricRefVO(code, null).outputName();
        List<FilterVO> keptHaving = having.stream()
                .filter(item -> item.getField() != null
                        && (item.getField().equalsIgnoreCase(code)
                        || item.getField().equalsIgnoreCase(keptOutput)))
                .toList();
        return copy(List.of(new MetricRefVO(code, null)), dimensions, filters, keptHaving, timeRange, orderBy);
    }

    public QueryIRVO withTimeRange(TimeRangeVO newTimeRange) {
        return copy(metrics, dimensions, filters, having, newTimeRange, orderBy);
    }

    /** 换掉筛选条件、分组维度与排序（下钻用）。 */
    public QueryIRVO withFiltersAndDimensions(List<FilterVO> newFilters, List<DimensionVO> newDimensions,
                                              String newOrderBy) {
        return copy(metrics, newDimensions, newFilters, having, timeRange, newOrderBy);
    }

    public QueryIRVO withHaving(List<FilterVO> newHaving) {
        return copy(metrics, dimensions, filters, newHaving, timeRange, orderBy);
    }

    /** 拷贝骨架。 */
    private QueryIRVO copy(List<MetricRefVO> newMetrics, List<DimensionVO> newDimensions,
                           List<FilterVO> newFilters, List<FilterVO> newHaving,
                           TimeRangeVO newTimeRange, String newOrderBy) {
        QueryIRVO out = new QueryIRVO(metric, newMetrics, newDimensions, newFilters, newHaving,
                newTimeRange, newOrderBy, sortByTime, limit);
        return out;
    }
}
