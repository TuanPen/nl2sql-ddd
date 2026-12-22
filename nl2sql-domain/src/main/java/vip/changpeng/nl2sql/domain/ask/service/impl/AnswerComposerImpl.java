package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAnswerComposer;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 模板化作答。 */
@Service
public class AnswerComposerImpl implements IAnswerComposer {

    /** 列表模式最多列这么多个取值，再多加"等" */
    private static final int MAX_LISTING = 12;

    /** 数值统一格式：千分位、最多 4 位小数、去掉尾零 */
    private static final String NUM_PATTERN = "#,##0.####";

    /** 比值列显示成百分数时的格式 */
    private static final String PCT_PATTERN = "#,##0.##";

    private static final String PCT_UNIT = "%";

    /** 空结果的口径说明里，没有指标时的占位 */
    private static final String NO_CALIBER = "无";

    @Override
    public AnswerVO compose(AnswerRequestVO request) {
        AskOutcomeVO outcome = request == null ? null : request.getOutcome();
        if (outcome == null) {
            return AnswerVO.text("没有可用的查询结果。", AskChannelEnumVO.NONE);
        }
        SemanticModelAggregate model = request.getModel();
        return switch (outcome.getStatus()) {
            case CLARIFY -> clarifyFromOutcome(outcome);
            case REFUSED -> AnswerVO.text("这个问题暂时答不了："
                    + StringUtils.defaultIfBlank(outcome.getUnsupported(), "当前语义层覆盖不了")
                    + "。", AskChannelEnumVO.NONE);
            case FAILED -> AnswerVO.text("这次没能完成查询，请稍后重试，或换一种问法。",
                    outcome.getChannel());
            case EMPTY, ANSWERED -> answered(request, model, outcome);
            // 预览不产生答案：它还没执行。
            case PREVIEW -> AnswerVO.text("已生成查询计划，请确认后执行。", outcome.getChannel());
        };
    }

    // ── 通道分派 ──────────────────────────────────────────────────────────

    private AnswerVO answered(AnswerRequestVO request, SemanticModelAggregate model,
                              AskOutcomeVO outcome) {
        if (outcome.byFreeform()) {
            return freeformAnswer(outcome);
        }
        // 低置信只在通道 A 判：缓存命中时 recall 为 null（没跑召回），无从判断， 而那条计划本身已经过校验，不必再拿一个不存在的分数去否决它
        RecallResultVO recall = outcome.getRecall();
        if (recall != null && !recall.isConfidence()) {
            return lowConfidenceClarify(outcome, recall, model);
        }
        return irAnswer(request, model, outcome);
    }

    /** 召回不可靠时不作答。 */
    private AnswerVO lowConfidenceClarify(AskOutcomeVO outcome, RecallResultVO recall,
                                          SemanticModelAggregate model) {
        List<String> options = new ArrayList<>();
        for (String table : recall.getTables()) {
            String label = model == null ? null
                    : model.findTable(table).map(MetaTableEntity::getBizName).orElse(null);
            if (StringUtils.isNotBlank(label) && !options.contains(label)) {
                options.add(label);
            }
            if (options.size() >= 3) {
                break;
            }
        }
        FreeformClarifyVO question = FreeformClarifyVO.builder()
                .id("target")
                .question("这次没能确定你问的是哪个业务对象，能具体说是哪张表或哪个指标吗？")
                .options(options)
                .allowFreeText(true)
                .build();
        return AnswerVO.builder()
                .text("我不太确定你问的是哪一块数据，先确认一下再算，避免给你一个口径不对的数字。")
                .clarifying(true)
                .clarify(List.of(question))
                .channel(outcome.getChannel())
                .build();
    }

    private AnswerVO clarifyFromOutcome(AskOutcomeVO outcome) {
        List<FreeformClarifyVO> questions = outcome.getClarify();
        String first = questions.isEmpty() ? null : questions.get(0).getQuestion();
        String text = StringUtils.isBlank(first)
                ? "需要你先补充一点信息才能继续。"
                : "还需要确认一点：" + first;
        return AnswerVO.builder()
                .text(text)
                .clarifying(true)
                .clarify(questions)
                .channel(outcome.getChannel())
                .build();
    }

    // ── 通道 B：只做"说清数字 + 说清假设"，不套 A 的句式 ──────────────────

    private AnswerVO freeformAnswer(AskOutcomeVO outcome) {
        QueryResultVO result = outcome.getResult();
        StringBuilder sb = new StringBuilder();
        if (result == null || result.hasNoData()) {
            sb.append("这次没有查到符合条件的数据。");
        } else {
            sb.append(freeformNumbers(result, outcome.getLabels()));
        }

        if (StringUtils.isNotBlank(outcome.getReasoning())) {
            sb.append("取数思路：").append(outcome.getReasoning().trim());
            if (!outcome.getReasoning().endsWith("。")) {
                sb.append('。');
            }
        }
        List<String> assumptions = outcome.getAssumptions();
        if (assumptions != null && !assumptions.isEmpty()) {
            sb.append("本次取数的假设：");
            for (int i = 0; i < assumptions.size(); i++) {
                sb.append(i == 0 ? "" : "；").append(i + 1).append("）").append(assumptions.get(i).trim());
            }
            sb.append('。');
        }
        // 这句话不能省：B 的数字与 A 的数字长得一样，用户无从分辨口径是否经过确认
        sb.append("（本次结果由模型直接编写 SQL 得到，口径未经语义层确认，请核对后使用）");

        Map<String, String> labels = new LinkedHashMap<>();
        List<String> columns = new ArrayList<>();
        if (result != null) {
            for (String column : result.getColumns()) {
                String label = labelOfFreeform(column, outcome.getLabels());
                labels.put(column, label);
                columns.add(label);
            }
        }
        return AnswerVO.builder()
                .text(sb.toString())
                .columns(columns)
                .labels(labels)
                .channel(AskChannelEnumVO.FREEFORM)
                .build();
    }

    /** B 的数字：单值一句话，多行说清行数与首行 */
    private String freeformNumbers(QueryResultVO result, Map<String, String> labels) {
        if (result.rowCount() == 1 && result.getColumns().size() == 1) {
            String column = result.getColumns().get(0);
            return labelOfFreeform(column, labels) + "为 "
                    + plain(result.getRows().get(0).get(0)) + "。";
        }
        StringBuilder sb = new StringBuilder("共 ").append(result.rowCount()).append(" 行。");
        if (!result.getRows().isEmpty()) {
            sb.append("第一行：");
            List<String> cells = new ArrayList<>();
            List<Object> row = result.getRows().get(0);
            for (int i = 0; i < result.getColumns().size() && i < row.size(); i++) {
                String column = result.getColumns().get(i);
                cells.add(labelOfFreeform(column, labels) + "=" + plain(row.get(i)));
            }
            sb.append(String.join("，", cells)).append('。');
        }
        return sb.toString();
    }

    private String labelOfFreeform(String column, Map<String, String> labels) {
        if (labels == null || labels.isEmpty()) {
            return column;
        }
        for (Map.Entry<String, String> entry : labels.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(column) && StringUtils.isNotBlank(entry.getValue())) {
                return entry.getValue();
            }
        }
        return column;
    }

    // ── 通道 A：四类模板 ──────────────────────────────────────────────────

    private AnswerVO irAnswer(AnswerRequestVO request, SemanticModelAggregate model,
                              AskOutcomeVO outcome) {
        QueryIRVO ir = outcome.getIr();
        QueryResultVO result = outcome.getResult() == null ? QueryResultVO.empty() : outcome.getResult();
        List<Col> cols = result.getColumns().isEmpty()
                ? irCols(ir, model) : columns(ir, result.getColumns(), model);

        Map<String, String> labels = new LinkedHashMap<>();
        List<String> headers = new ArrayList<>();
        for (Col col : cols) {
            labels.put(col.alias, col.label);
            headers.add(col.label);
        }

        String text;
        if (ir == null || ir.listing()) {
            text = listingText(result, cols);
        } else if (result.hasNoData()) {
            text = emptyText(ir, cols, model);
        } else if (dimensions(ir).isEmpty()) {
            text = scalarText(ir, result, cols, model);
        } else if (ir.sortsByTimeDimension()) {
            text = timeSeriesText(ir, result, cols);
        } else if (isShare(cols)) {
            text = shareText(ir, result, cols);
        } else {
            text = groupText(ir, result, cols);
        }
        return AnswerVO.builder()
                .text(text)
                .columns(headers)
                .labels(labels)
                .channel(AskChannelEnumVO.IR)
                .build();
    }

    /** 列表模式：只列维度取值，不套排名称谓 */
    private String listingText(QueryResultVO result, List<Col> cols) {
        if (cols.isEmpty()) {
            return "没有查询到符合条件的数据。";
        }
        Col dim = cols.get(0);
        List<String> values = new ArrayList<>();
        for (int i = 0; i < result.rowCount(); i++) {
            String value = cell(dim, result.getRows().get(i).get(0));
            if (StringUtils.isNotBlank(value)) {
                values.add(value);
            }
        }
        if (values.isEmpty()) {
            return "没有查询到符合条件的数据。";
        }
        List<String> shown = values.subList(0, Math.min(values.size(), MAX_LISTING));
        return "共 " + result.rowCount() + " 个" + dim.label + "：" + String.join("、", shown)
                + (values.size() > shown.size() ? " 等" : "") + "。";
    }

    /** 单值：不分组时 SUM/AVG 在空集上返回一行 NULL，必须先判整行全空 */
    private String scalarText(QueryIRVO ir, QueryResultVO result, List<Col> cols,
                              SemanticModelAggregate model) {
        List<Col> metrics = metricCols(cols);
        if (metrics.isEmpty()) {
            // 没有维度也没有指标，只可能是编译层给了不认识的形状；当空结果处理比编一个数字安全
            return emptyText(ir, cols, model);
        }
        List<Object> raw = result.getRows().get(0);
        if (allNull(raw)) {
            return emptyText(ir, cols, model);
        }
        if (metrics.size() == 1) {
            Col col = metrics.get(0);
            return col.label + "为 " + cell(col, raw.get(indexOf(cols, col))) + "。";
        }
        List<String> parts = new ArrayList<>();
        for (Col col : metrics) {
            parts.add(col.label + " 为 " + cell(col, raw.get(indexOf(cols, col))));
        }
        return String.join("，", parts) + "。";
    }

    /** 时间序列：说清跨了几段、从哪到哪、最高最低各在哪一期。 */
    private String timeSeriesText(QueryIRVO ir, QueryResultVO result, List<Col> cols) {
        List<Col> metrics = metricCols(cols);
        if (metrics.isEmpty() || cols.isEmpty()) {
            return "查询到了数据，但结果里没有可解释的列。";
        }
        Col dim = cols.get(0);
        Col primary = metrics.get(0);
        int primaryIndex = indexOf(cols, primary);
        List<DimensionVO> dims = dimensions(ir);
        String grain = dims.isEmpty() || dims.get(0).grainEnum() == null
                ? "时段" : dims.get(0).grainEnum().getInfo();
        int rows = result.rowCount();
        String count = "共 " + rows + " 个" + grain;

        boolean asc = !"DESC".equalsIgnoreCase(ir.getOrderBy());
        Object begin = dimValue(result, asc ? 0 : rows - 1);
        Object end = dimValue(result, asc ? rows - 1 : 0);
        String span = String.valueOf(begin).equals(String.valueOf(end))
                ? "（" + begin + "）" : "（" + begin + " 至 " + end + "）";

        int hi = -1;
        int lo = -1;
        BigDecimal hiValue = null;
        BigDecimal loValue = null;
        for (int i = 0; i < rows; i++) {
            BigDecimal value = numberOf(result.getRows().get(i).get(primaryIndex));
            if (value == null) {
                continue;
            }
            if (hiValue == null || value.compareTo(hiValue) > 0) {
                hiValue = value;
                hi = i;
            }
            if (loValue == null || value.compareTo(loValue) < 0) {
                loValue = value;
                lo = i;
            }
        }
        if (hi < 0 || lo < 0) {
            // 整列都是 NULL：说"均为空"比编一个 0 更诚实
            return count + span + "，" + primary.label + "均为空。";
        }
        String body = rows == 1
                ? primary.label + " " + cell(primary, result.getRows().get(0).get(primaryIndex))
                : primary.label + "最高的是 " + dimValue(result, hi)
                        + "（" + cell(primary, result.getRows().get(hi).get(primaryIndex)) + "），最低的是 "
                        + dimValue(result, lo)
                        + "（" + cell(primary, result.getRows().get(lo).get(primaryIndex)) + "）";

        // 其余指标不能因为"走势只看主指标"就整列吞掉：问「本月比上月增长多少」时， 第二列就是环比，吞掉等于把用户问的那一项藏起来
        StringBuilder extra = new StringBuilder();
        int latest = asc ? rows - 1 : 0;
        for (int i = 1; i < metrics.size(); i++) {
            Col col = metrics.get(i);
            extra.append("；");
            if (rows > 1) {
                extra.append("最近一期（").append(dimValue(result, latest)).append("）");
            }
            extra.append(col.label).append(' ').append(cell(col, result.getRows().get(latest)
                    .get(indexOf(cols, col))));
        }
        return count + span + "，" + body + extra + "。";
    }

    /** 分组：降序说"排名第一"，升序说"第一组"——升序时第一行是最小的一组 */
    private String groupText(QueryIRVO ir, QueryResultVO result, List<Col> cols) {
        List<Col> metrics = metricCols(cols);
        if (metrics.isEmpty() || cols.isEmpty()) {
            return "查询到了数据，但结果里没有可解释的列。";
        }
        Col dim = cols.get(0);
        List<Object> top = result.getRows().get(0);
        StringBuilder tail = new StringBuilder();
        for (Col col : metrics) {
            tail.append(tail.length() == 0 ? "" : "，")
                    .append(col.label).append(' ').append(cell(col, top.get(indexOf(cols, col))));
        }
        String lead = "ASC".equalsIgnoreCase(ir.getOrderBy())
                ? "共 " + result.rowCount() + " 组，按「" + dim.label + "」分组并按「"
                        + metrics.get(0).label + "」升序排列，第一组是「"
                        + cell(dim, top.get(0)) + "」，"
                : "共 " + result.rowCount() + " 组，按「" + dim.label + "」排名第一的是「"
                        + cell(dim, top.get(0)) + "」，";
        return lead + tail + "。";
    }

    /** 占比：这类列的值是 0~1 的比值，措辞与"排名第一"不同——用户问的是结构，不是冠军 */
    private String shareText(QueryIRVO ir, QueryResultVO result, List<Col> cols) {
        List<Col> metrics = metricCols(cols);
        if (metrics.isEmpty() || cols.isEmpty()) {
            return "查询到了数据，但结果里没有可解释的列。";
        }
        Col dim = cols.get(0);
        List<Object> top = result.getRows().get(0);
        return "共 " + result.rowCount() + " 组，「" + cell(dim, top.get(0)) + "」的"
                + metrics.get(0).label + "最高，为 " + cell(metrics.get(0), top.get(indexOf(cols, metrics.get(0))))
                + "。";
    }

    private String emptyText(QueryIRVO ir, List<Col> cols, SemanticModelAggregate model) {
        List<Col> usable = cols.isEmpty() ? irCols(ir, model) : cols;
        List<Col> metrics = metricCols(usable);
        String caliber = metrics.isEmpty() ? NO_CALIBER : caliberOf(metrics.get(0), model);
        return "没有查询到符合条件的数据（口径：" + caliber
                + "；已应用条件：" + describeConditions(ir, model) + "）"
                + futureRangeHint(ir) + "。";
    }

    /** 时间区间落在未来时的提示。 */
    private String futureRangeHint(QueryIRVO ir) {
        // TimeRangeVO 的 from/to 是字符串（IR 里统一用 ISO 文本，方便 JSON 往返）， 所以要自己解析。
        if (ir == null) {
            return "";
        }
        TimeRangeVO range = ir.getTimeRange();
        if (range == null) {
            // 没有 timeRange 时，时间条件可能落在 filters 里（编译层在部分路径下会把 时间转成普通过滤条件）。
            return hintFromFilters(ir);
        }
        String toText = ir.getTimeRange().getTo();
        LocalDate to = parseIsoOrNull(toText);
        LocalDate today = LocalDate.now();
        if (to == null || !to.isAfter(today)) {
            return "";
        }
        return "。时间区间 " + ir.getTimeRange().getFrom() + " ~ " + toText
                + " 晚于系统当前日期 " + today
                + "，若本库数据不是最新的，请改用具体年月（如“2025年12月”）再问一次";
    }

    /** ISO 日期解析；失败返回 null（不猜、不抛） */
    private static LocalDate parseIsoOrNull(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        try {
            return LocalDate.parse(StringUtils.left(text.trim(), 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 从 filters 里找时间条件的上界。 */
    private String hintFromFilters(QueryIRVO ir) {
        List<FilterVO> filters = ir.getFilters();
        if (filters == null) {
            return "";
        }
        LocalDate today = LocalDate.now();
        LocalDate latest = null;
        String latestText = null;
        for (FilterVO f : filters) {
            // FilterVO 的值是列表（IN / BETWEEN 这类算子要多个值），不是单值字段
            if (f == null || f.getValues() == null) {
                continue;
            }
            for (String raw : f.getValues()) {
                LocalDate d = parseIsoOrNull(raw);
                if (d != null && (latest == null || d.isAfter(latest))) {
                    latest = d;
                    latestText = raw;
                }
            }
        }
        if (latest == null || !latest.isAfter(today)) {
            return "";
        }
        return "。查询条件里的日期 " + latestText + " 晚于系统当前日期 " + today
                + "，若本库数据不是最新的，请改用具体年月（如“2025年12月”）再问一次";
    }

    // ── 列、指标与格式化 ──────────────────────────────────────────────────

    /** 一列结果在文案里的身份 */
    private static final class Col {

        private final String alias;

        private final String label;

        private final String unit;

        /** 值是否为 0~1 的比值（后置算子产出），显示时乘 100 */
        private final boolean percent;

        /** 维度列为 null */
        private final MetricRefVO ref;

        private Col(String alias, String label, String unit, boolean percent, MetricRefVO ref) {
            this.alias = alias;
            this.label = label;
            this.unit = unit;
            this.percent = percent;
            this.ref = ref;
        }
    }

    private List<Col> columns(QueryIRVO ir, List<String> resultColumns, SemanticModelAggregate model) {
        List<Col> cols = new ArrayList<>();
        if (resultColumns == null || resultColumns.isEmpty()) {
            return cols;
        }
        for (String column : resultColumns) {
            DimensionVO dim = findDimension(ir, column);
            if (dim != null) {
                cols.add(new Col(column, dimensionLabel(dim, model), null, false, null));
                continue;
            }
            MetricRefVO ref = findMetric(ir, column);
            if (ref == null) {
                cols.add(new Col(column, column, null, false, null));
                continue;
            }
            cols.add(new Col(column, metricLabel(ref, model), unitOf(ref, model),
                    percentColumn(ref), ref));
        }
        return cols;
    }

    /** 按 IR 顺序推导列：维度在前、指标在后，与编译器的 SELECT 顺序一致 */
    private List<Col> irCols(QueryIRVO ir, SemanticModelAggregate model) {
        List<Col> cols = new ArrayList<>();
        for (DimensionVO dim : dimensions(ir)) {
            cols.add(new Col(dim.alias(), dimensionLabel(dim, model), null, false, null));
        }
        for (MetricRefVO ref : metrics(ir)) {
            cols.add(new Col(ref.outputName(), metricLabel(ref, model), unitOf(ref, model),
                    percentColumn(ref), ref));
        }
        return cols;
    }

    private DimensionVO findDimension(QueryIRVO ir, String column) {
        for (DimensionVO dim : dimensions(ir)) {
            if (column.equalsIgnoreCase(dim.alias())) {
                return dim;
            }
        }
        return null;
    }

    private MetricRefVO findMetric(QueryIRVO ir, String column) {
        for (MetricRefVO ref : metrics(ir)) {
            if (column.equalsIgnoreCase(ref.outputName())) {
                return ref;
            }
        }
        return null;
    }

    private String dimensionLabel(DimensionVO dim, SemanticModelAggregate model) {
        String bizName = columnBizName(dim.getField(), model);
        if (dim.bucketized()) {
            return bizName + "（分档）";
        }
        if (dim.grainEnum() != null) {
            return bizName + "（按" + dim.grainEnum().getInfo() + "）";
        }
        return bizName;
    }

    private String metricLabel(MetricRefVO ref, SemanticModelAggregate model) {
        if (ref.hasPost()) {
            PostOpEnumVO op = ref.getPost().opEnum();
            String source = metricBizName(sourceOf(ref), model);
            return op == null ? ref.outputName() : source + op.getInfo();
        }
        MetaMetricEntity metric = metricOf(ref, model);
        if (metric != null) {
            return metric.getBizName();
        }
        if (ref.ratio() && ref.getRatioOf() != null && ref.getRatioOf().size() == 2) {
            // ratioOf 里存的是指标 code，不是列名：拿它当列名查会退化成 "cnt_sd_sales_order_line÷cnt_sd_sales_order" 这样的表头
            return metricBizName(ref.getRatioOf().get(0), model) + "÷"
                    + metricBizName(ref.getRatioOf().get(1), model);
        }
        return ref.outputName();
    }

    /** 这一列的数值要不要按百分数显示。 */
    private boolean percentColumn(MetricRefVO ref) {
        if (!ref.hasPost()) {
            return false;
        }
        PostOpEnumVO op = ref.getPost().opEnum();
        return op == PostOpEnumVO.RATIO_TO_TOTAL || op == PostOpEnumVO.MOM || op == PostOpEnumVO.YOY;
    }

    private String unitOf(MetricRefVO ref, SemanticModelAggregate model) {
        if (ref.hasPost()) {
            // 派生列没有自己的单位：累计沿用源指标的，其余是比值（显示成百分数，不用单位）
            if (ref.getPost().opEnum() == PostOpEnumVO.CUMULATIVE) {
                MetaMetricEntity source = model == null ? null
                        : model.findMetric(sourceOf(ref)).orElse(null);
                return source == null ? null : source.getUnit();
            }
            return null;
        }
        MetaMetricEntity metric = metricOf(ref, model);
        return metric == null ? null : metric.getUnit();
    }

    private MetaMetricEntity metricOf(MetricRefVO ref, SemanticModelAggregate model) {
        return model == null ? null : model.findMetric(ref.getCode()).orElse(null);
    }

    private String sourceOf(MetricRefVO ref) {
        return ref.getPost() == null ? null : ref.getPost().getOf();
    }

    private String metricBizName(String code, SemanticModelAggregate model) {
        if (StringUtils.isBlank(code)) {
            return "未知指标";
        }
        MetaMetricEntity metric = model == null ? null : model.findMetric(code).orElse(null);
        return metric == null || StringUtils.isBlank(metric.getBizName()) ? code : metric.getBizName();
    }

    private String columnBizName(String qualifiedName, SemanticModelAggregate model) {
        if (StringUtils.isBlank(qualifiedName)) {
            return "未知列";
        }
        if (model == null) {
            return qualifiedName;
        }
        MetaColumnEntity column = model.findColumn(qualifiedName).orElse(null);
        return column == null || StringUtils.isBlank(column.getBizName())
                ? qualifiedName : column.getBizName();
    }

    private String caliberOf(Col col, SemanticModelAggregate model) {
        MetricRefVO ref = col.ref;
        if (ref == null) {
            return NO_CALIBER;
        }
        MetaMetricEntity metric = metricOf(ref, model);
        if (metric != null && metric.getCaliber() != null
                && StringUtils.isNotBlank(metric.getCaliber().getCaliberDesc())) {
            // 只出人话口径，不出 baseFilter：那是 SQL 片段，会把表名列名带出去
            return metric.getCaliber().getCaliberDesc();
        }
        return StringUtils.isBlank(col.label) ? NO_CALIBER : col.label;
    }

    private String cell(Col col, Object value) {
        if (value == null) {
            return nullReason(col.ref);
        }
        if (value instanceof Number number) {
            BigDecimal decimal = new BigDecimal(number.toString());
            if (col.percent) {
                return format(decimal.multiply(BigDecimal.valueOf(100)), PCT_PATTERN) + PCT_UNIT;
            }
            return format(decimal, NUM_PATTERN) + unitSuffix(col.unit);
        }
        if (value instanceof Boolean flag) {
            return flag ? "是" : "否";
        }
        String text = String.valueOf(value);
        // 打码后的单元格是 ""，原样输出；写成空会让人以为这一列没有值
        return text.isBlank() ? "空" : text;
    }

    private String plain(Object value) {
        if (value == null) {
            return "-";
        }
        if (value instanceof Number number) {
            return format(new BigDecimal(number.toString()), NUM_PATTERN);
        }
        return String.valueOf(value);
    }

    private String unitSuffix(String unit) {
        if (StringUtils.isBlank(unit)) {
            return "";
        }
        String trimmed = unit.trim();
        return PCT_UNIT.equals(trimmed) ? PCT_UNIT : " " + trimmed;
    }

    /** 每次 new：DecimalFormat 非线程安全，而本类是单例 */
    private String format(BigDecimal value, String pattern) {
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        return format.format(value);
    }

    /** 空值的原因。 */
    private String nullReason(MetricRefVO ref) {
        if (ref == null) {
            return "本期无数据";
        }
        if (ref.ratio()) {
            return "无法计算（分子或分母为空）";
        }
        if (ref.hasPost()) {
            PostOpEnumVO op = ref.getPost().opEnum();
            if (op == PostOpEnumVO.MOM) {
                return "无法计算（统计区间内没有上一期）";
            }
            if (op == PostOpEnumVO.YOY) {
                return "无法计算（统计区间内没有去年同期）";
            }
            if (op == PostOpEnumVO.RATIO_TO_TOTAL) {
                return "无法计算（分母为 0）";
            }
            if (op == PostOpEnumVO.CUMULATIVE) {
                return "无法计算（区间内没有数据）";
            }
        }
        return "本期无数据";
    }

    // ── 条件描述 ──────────────────────────────────────────────────────────

    /** 把已应用的条件写成人话，枚举值翻回中文。 */
    private String describeConditions(QueryIRVO ir, SemanticModelAggregate model) {
        if (ir == null) {
            return "无额外条件";
        }
        List<String> parts = new ArrayList<>();
        TimeRangeVO range = ir.getTimeRange();
        if (range != null && (StringUtils.isNotBlank(range.getFrom())
                || StringUtils.isNotBlank(range.getTo()))) {
            parts.add("时间 " + StringUtils.defaultIfBlank(range.getFrom(), "-")
                    + " ~ " + StringUtils.defaultIfBlank(range.getTo(), "-"));
        }
        for (FilterVO filter : filters(ir.getFilters())) {
            parts.add(conditionText(filter, model, null));
        }
        for (FilterVO filter : filters(ir.getHaving())) {
            parts.add(conditionText(filter, model, "分组后"));
        }
        List<String> dims = new ArrayList<>();
        for (DimensionVO dim : dimensions(ir)) {
            dims.add(dimensionLabel(dim, model));
        }
        if (!dims.isEmpty()) {
            parts.add("按 " + String.join("/", dims) + " 分组");
        }
        return parts.isEmpty() ? "无额外条件" : String.join("；", parts);
    }

    private String conditionText(FilterVO filter, SemanticModelAggregate model, String prefix) {
        if (filter == null) {
            return "";
        }
        String field = filter.getField();
        String label = columnBizName(field, model);
        MetaColumnEntity column = model == null || field == null ? null
                : model.findColumn(field).orElse(null);
        List<String> values = new ArrayList<>();
        for (String value : filter.getValues() == null ? List.<String>of() : filter.getValues()) {
            values.add(column != null && column.getOptions() != null
                    ? column.getOptions().getOrDefault(value, value) : value);
        }
        String op = operatorText(filter.opEnum(), filter.getOp());
        String body = label + " " + op + (values.isEmpty() ? "" : " " + String.join("/", values));
        return prefix == null ? body : prefix + " " + body;
    }

    /** 算子的中文说法。 */
    private String operatorText(FilterOpEnumVO op, String raw) {
        if (op == null) {
            return StringUtils.defaultIfBlank(raw, "满足");
        }
        return switch (op) {
            case EQ -> "=";
            case NE -> "≠";
            case GT -> ">";
            case GTE -> "≥";
            case LT -> "<";
            case LTE -> "≤";
            case IN -> "属于";
            case NOT_IN -> "不属于";
            case LIKE -> "包含";
            case BETWEEN -> "介于";
            case IS_NULL -> "为空";
            case IS_NOT_NULL -> "不为空";
        };
    }

    // ── 小工具 ────────────────────────────────────────────────────────────

    /** SUM/AVG 在空集上返回一行 NULL，这类"有行但没值"要当空结果处理 */
    private boolean allNull(List<Object> row) {
        if (row == null || row.isEmpty()) {
            return true;
        }
        for (Object value : row) {
            if (value != null) {
                return false;
            }
        }
        return true;
    }

    private int indexOf(List<Col> cols, Col target) {
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i) == target) {
                return i;
            }
        }
        return -1;
    }

    private List<Col> metricCols(List<Col> cols) {
        List<Col> metrics = new ArrayList<>();
        for (Col col : cols) {
            if (col.ref != null) {
                metrics.add(col);
            }
        }
        return metrics;
    }

    private boolean isShare(List<Col> cols) {
        List<Col> metrics = metricCols(cols);
        return !metrics.isEmpty() && metrics.get(0).ref.hasPost()
                && metrics.get(0).ref.getPost().opEnum() == PostOpEnumVO.RATIO_TO_TOTAL;
    }

    private Object dimValue(QueryResultVO result, int row) {
        Object value = result.getRows().get(row).get(0);
        return value == null ? "-" : value;
    }

    private static BigDecimal numberOf(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private List<MetricRefVO> metrics(QueryIRVO ir) {
        return ir == null || ir.getMetrics() == null ? List.of() : ir.getMetrics();
    }

    private List<DimensionVO> dimensions(QueryIRVO ir) {
        return ir == null || ir.getDimensions() == null ? List.of() : ir.getDimensions();
    }

    private List<FilterVO> filters(List<FilterVO> filters) {
        return filters == null ? List.of() : filters;
    }
}
