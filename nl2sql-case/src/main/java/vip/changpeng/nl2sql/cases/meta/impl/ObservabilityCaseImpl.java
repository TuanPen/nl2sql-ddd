package vip.changpeng.nl2sql.cases.meta.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.ExampleViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.QueryLogViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IObservabilityCase;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IExampleRepository;
import vip.changpeng.nl2sql.domain.meta.service.ExampleCandidateScorer;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.monitor.adapter.repository.IQueryLogRepository;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogBriefVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogDetailVO;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 示例库与问答日志。 */
@Slf4j
@Service
public class ObservabilityCaseImpl implements IObservabilityCase {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 示例的两种来源。 */
    private static final java.util.Set<String> ALLOWED_KINDS = java.util.Set.of("seed", "promoted");

    private final IExampleRepository exampleRepository;

    private final IQueryLogRepository queryLogRepository;

    private final DatasetGuard datasetGuard;

    private final IMetaSnapshotCase snapshotCase;

    private final javax.sql.DataSource dataSource;

    /** 读日志里的 IR 形状：case 层不引 Jackson，走领域端口（实现在 infrastructure） */
    private final IIrParsePort irParsePort;

    public ObservabilityCaseImpl(IExampleRepository exampleRepository,
                                 IQueryLogRepository queryLogRepository,
                                 DatasetGuard datasetGuard,
                                 IMetaSnapshotCase snapshotCase,
                                 javax.sql.DataSource dataSource,
                                 IIrParsePort irParsePort) {
        this.exampleRepository = exampleRepository;
        this.queryLogRepository = queryLogRepository;
        this.datasetGuard = datasetGuard;
        this.snapshotCase = snapshotCase;
        this.dataSource = dataSource;
        this.irParsePort = irParsePort;
    }

    // 示例库

    @Override
    public List<ExampleViewDTO> listExamples(String datasetCode, Long actingTenantId, String kind) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        return exampleRepository.list(dataset.getCode(), dataset.getTenantId(), kind)
                .stream().map(this::toExampleDTO).toList();
    }

    @Override
    public long createExample(String datasetCode, Long actingTenantId, ExampleViewDTO dto) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        if (dto == null || StringUtils.isBlank(dto.getQuestion())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "问句不能为空", "示例的核心就是问句，它会被拼进提示词");
        }
        String kind = StringUtils.defaultIfBlank(dto.getKind(), "seed");
        if (!ALLOWED_KINDS.contains(kind)) {
            // 严格拒绝而不是静默纠正：kind 决定"评测时是否排除这条"， 写错一个值会让评测用线上错题当标准答案，而准确度看起来还挺好
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "示例类型不合法：" + kind, "可用取值：seed（人工登记）/ promoted（日志采纳）");
        }
        long id = exampleRepository.insert(dataset.getCode(), dataset.getTenantId(),
                IExampleRepository.ExampleEntity.builder()
                        .kind(kind)
                        .question(dto.getQuestion().trim())
                        .metric(StringUtils.trimToNull(dto.getMetric()))
                        .tags(dto.getTags() == null ? List.of() : dto.getTags())
                        .ir(StringUtils.trimToNull(dto.getIr()))
                        .sqlText(StringUtils.trimToNull(dto.getSqlText()))
                        .enabled(true)
                        .ord(0)
                        .build());
        log.info("新增示例: dataset={} kind={} id={}", dataset.getCode(), kind, id);
        return id;
    }

    @Override
    public int deleteExample(String datasetCode, Long actingTenantId, long id) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int n = exampleRepository.delete(id, dataset.getCode(), dataset.getTenantId());
        if (n == 0) {
            // 0 行说明不存在或不属于这个数据集。
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "示例不存在：" + id, "刷新页面后重试");
        }
        return n;
    }

    // 示例候选

    private static final String CANDIDATE_SQL = """
            SELECT q.id, q.question, q.metric, q.ir::text AS ir, q.channel, q.sql_text,
                   q.row_count, q.created_at,
                   COALESCE((SELECT string_agg(f.verdict, ',') FROM query_feedback f
                             WHERE f.query_log_id = q.id), '') AS feedback
            FROM query_log q
            WHERE q.dataset_id = ? AND q.tenant_id = ?
              AND q.outcome = 'OK'
              AND (q.ir IS NOT NULL OR (q.channel = 'freeform' AND q.sql_text IS NOT NULL))
              AND COALESCE(q.row_count, 0) > 0
              AND COALESCE(q.cache_hit, false) = false
            ORDER BY q.id DESC LIMIT ?
            """;

    private static final String RETRY_SQL = """
            SELECT id, question, outcome, stage, error, created_at FROM query_log
            WHERE dataset_id = ? AND tenant_id = ? AND outcome <> 'OK'
            ORDER BY id DESC LIMIT 30
            """;

    private static final String SOURCE_SQL = """
            SELECT id, question, metric, ir::text AS ir, channel, sql_text FROM query_log
            WHERE id = ? AND dataset_id = ? AND tenant_id = ?
            """;

    /** 从日志推荐候选：先由 SQL 筛「答对、有结果、非缓存命中」，再打分、去重、按指标限额。 */
    @Override
    public Map<String, Object> exampleCandidates(String datasetCode, Long actingTenantId, int limit) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int cap = Math.max(1, Math.min(limit, 100));
        List<Map<String, Object>> rows = queryRows(CANDIDATE_SQL,
                dataset.getCode(), dataset.getTenantId(), cap * 4);
        Set<String> existing = existingQuestions(dataset);
        Map<String, String> metricNames = metricBizNames(datasetCode, actingTenantId);

        List<Map<String, Object>> scored = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String ir = str(row.get("ir"));
            String channel = str(row.get("channel"));
            String sqlText = str(row.get("sql_text"));
            List<String> feedback = splitFeedback(str(row.get("feedback")));
            boolean confirmed = feedback.contains("GOOD");
            boolean hasIr = !ir.isBlank();
            boolean hasSql = "freeform".equals(channel) && !sqlText.isBlank();
            // B 通道（只有 SQL、没有 IR）必须有人点过「有用」才推荐： 模型直写的 SQL 没人确认过口径，静默推荐等于把猜测包装成标准问法
            if (!hasIr && !confirmed) {
                continue;
            }
            Shape shape = shapeOf(ir);
            String metric = str(row.get("metric"));
            boolean metricAlive = metric.isBlank() || metricNames.containsKey(metric);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("queryLogId", asLong(row.get("id")));
            item.put("question", str(row.get("question")));
            item.put("metric", metric.isBlank() ? null : metric);
            item.put("metricBizName", metricNames.get(metric));
            item.put("dims", shape.dims);
            item.put("timeHint", shape.timeHint);
            item.put("rowCount", row.get("row_count"));
            item.put("feedback", feedback);
            item.put("channel", channel);
            item.put("filterCount", shape.filterCount);
            item.put("score", ExampleCandidateScorer.score(confirmed,
                    !shape.dims.isEmpty(), shape.timeHint != null, shape.filterCount));
            item.put("recommended", metricAlive);
            item.put("warn", metricAlive ? null : "指标已不在语义层，采纳后可能答不准");
            item.put("note", hasIr ? null : "模型直写 SQL，采纳后按 SQL 示例使用");
            scored.add(item);
        }
        // 稳定排序：同分时保留 id DESC 的顺序（新日志优先）
        scored.sort(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("score")).reversed());

        List<Map<String, Object>> promote = dedupe(scored, existing);
        List<Map<String, Object>> retry = new ArrayList<>();
        for (Map<String, Object> row : queryRows(RETRY_SQL, dataset.getCode(), dataset.getTenantId())) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("queryLogId", asLong(row.get("id")));
            item.put("question", str(row.get("question")));
            item.put("outcome", str(row.get("outcome")));
            item.put("stage", str(row.get("stage")));
            item.put("error", str(row.get("error")));
            item.put("at", String.valueOf(row.get("created_at")));
            retry.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("promote", promote);
        result.put("retry", retry);
        result.put("promotableTotal", rows.size());
        result.put("existingFewshot", existing.size());
        return result;
    }

    /** 采纳：IR 与 SQL 都从 服务端按 id 现取 ，不接受前端回传内容。 */
    @Override
    public Map<String, Object> adoptCandidates(String datasetCode, Long actingTenantId,
                                               List<Long> queryLogIds) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        if (queryLogIds == null || queryLogIds.isEmpty()) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "没有选中任何日志", "在候选表里勾选至少一条后再采纳");
        }
        if (queryLogIds.size() > 100) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "一次最多采纳 100 条", "分批采纳");
        }
        Set<String> existing = existingQuestions(dataset);
        List<String> skipped = new ArrayList<>();
        int added = 0;
        for (Long id : new LinkedHashSet<>(queryLogIds)) {
            if (id == null || id <= 0) {
                skipped.add("日志 id 不合法");
                continue;
            }
            List<Map<String, Object>> src = queryRows(SOURCE_SQL,
                    id, dataset.getCode(), dataset.getTenantId());
            if (src.isEmpty()) {
                skipped.add("日志 " + id + " 不存在或不属本数据集");
                continue;
            }
            Map<String, Object> row = src.get(0);
            String question = str(row.get("question"));
            String ir = str(row.get("ir"));
            String sql = str(row.get("sql_text"));
            String channel = str(row.get("channel"));
            boolean hasIr = !ir.isBlank();
            boolean hasSql = "freeform".equals(channel) && !sql.isBlank();
            if (!hasIr && !hasSql) {
                skipped.add("日志 " + id + " 既没有 IR 也没有可用 SQL");
                continue;
            }
            if (question.isBlank()) {
                skipped.add("日志 " + id + " 问句为空");
                continue;
            }
            if (existing.contains(question)) {
                skipped.add("问句已在示例库：" + question);
                continue;
            }
            try {
                exampleRepository.insert(dataset.getCode(), dataset.getTenantId(),
                        IExampleRepository.ExampleEntity.builder()
                                .kind("promoted")
                                .question(question)
                                .metric(StringUtils.trimToNull(str(row.get("metric"))))
                                .tags(List.of())
                                .ir(hasIr ? ir : null)
                                .sqlText(hasSql ? sql : null)
                                .source(hasSql ? "freeform" : "promoted")
                                .sourceLogId(id)
                                .enabled(true)
                                .ord(0)
                                .build());
                existing.add(question);
                added++;
            } catch (RuntimeException e) {
                skipped.add("日志 " + id + " 写入失败：" + e.getMessage());
            }
        }
        log.info("采纳示例候选: dataset={} added={} skipped={}", dataset.getCode(), added, skipped.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("added", added);
        result.put("skipped", skipped);
        return result;
    }

    /** 贪心去重：已登记的问句、彼此相似的问句、以及同一指标超额的行都跳过 */
    private List<Map<String, Object>> dedupe(List<Map<String, Object>> scored, Set<String> existing) {
        List<Map<String, Object>> kept = new ArrayList<>();
        Map<String, Integer> perMetric = new HashMap<>();
        for (Map<String, Object> item : scored) {
            String metric = StringUtils.defaultIfBlank(str(item.get("metric")), "_none_");
            if (perMetric.getOrDefault(metric, 0) >= ExampleCandidateScorer.PER_METRIC_CAP) {
                continue;
            }
            String question = str(item.get("question"));
            if (existing.contains(question)
                    || kept.stream().anyMatch(k -> ExampleCandidateScorer.duplicate(
                            question, str(k.get("question"))))) {
                continue;
            }
            kept.add(item);
            perMetric.merge(metric, 1, Integer::sum);
        }
        return kept;
    }

    private Set<String> existingQuestions(DatasetEntity dataset) {
        Set<String> out = new LinkedHashSet<>();
        for (Map<String, Object> row : queryRows(
                "SELECT question FROM example WHERE dataset_id = ? AND tenant_id = ?",
                dataset.getCode(), dataset.getTenantId())) {
            String q = str(row.get("question"));
            if (!q.isBlank()) {
                out.add(q);
            }
        }
        return out;
    }

    private Map<String, String> metricBizNames(String datasetCode, Long actingTenantId) {
        Map<String, String> out = new HashMap<>();
        MetaSnapshotDTO snap = snapshotCase.load(datasetCode, actingTenantId);
        if (snap != null && snap.getMetrics() != null) {
            for (MetaSnapshotDTO.Metric m : snap.getMetrics()) {
                if (m.getCode() != null) {
                    out.put(m.getCode(), StringUtils.defaultIfBlank(m.getBizName(), m.getCode()));
                }
            }
        }
        return out;
    }

    /** 从 IR JSON 里取"这条问句复杂在哪"，解析失败按空形状处理（不影响候选推荐）。 */
    private Shape shapeOf(String ir) {
        Shape shape = new Shape();
        if (StringUtils.isBlank(ir)) {
            return shape;
        }
        try {
            IrParseResultVO parsed = irParsePort.parse(ir);
            QueryIRVO vo = parsed == null ? null : parsed.getIr();
            if (vo == null) {
                return shape;
            }
            if (vo.getDimensions() != null) {
                for (DimensionVO dim : vo.getDimensions()) {
                    if (dim != null && StringUtils.isNotBlank(dim.getField())) {
                        shape.dims.add(dim.getField());
                    }
                }
            }
            if (vo.getFilters() != null) {
                shape.filterCount = vo.getFilters().size();
            }
            TimeRangeVO time = vo.getTimeRange();
            if (time != null) {
                String from = StringUtils.trimToEmpty(time.getFrom());
                String to = StringUtils.trimToEmpty(time.getTo());
                String field = StringUtils.trimToEmpty(time.getField());
                if (!from.isBlank() || !to.isBlank()) {
                    shape.timeHint = from + "~" + to;
                } else if (!field.isBlank()) {
                    shape.timeHint = field;
                }
            }
        } catch (RuntimeException e) {
            log.debug("候选 IR 解析失败，按空形状处理: {}", e.getMessage());
        }
        return shape;
    }

    private static final class Shape {
        private final List<String> dims = new ArrayList<>();
        private int filterCount;
        private String timeHint;
    }

    private static List<String> splitFeedback(String value) {
        return value.isBlank() ? List.of() : List.of(value.split(","));
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long asLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    // 问答日志

    @Override
    public Map<String, Object> listLogs(String datasetCode, Long actingTenantId,
                                        String outcome, int page, int size) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 200));
        List<QueryLogBriefVO> rows = queryLogRepository.page(dataset.getCode(), dataset.getTenantId(),
                outcome, (safePage - 1) * safeSize, safeSize);
        int total = queryLogRepository.count(dataset.getCode(), dataset.getTenantId(), outcome);

        List<QueryLogViewDTO> items = new ArrayList<>();
        for (QueryLogBriefVO row : rows) {
            items.add(toLogDTO(row));
        }
        // 返回 Map 而不是专用 DTO：这三个键只有分页器在用， 为它建一个 DTO 会让 api 模块多一个只为分页存在的类型
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    @Override
    public QueryLogViewDTO getLog(String datasetCode, Long actingTenantId, long id) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        QueryLogDetailVO detail = queryLogRepository.findDetail(id, dataset.getTenantId());
        if (detail == null) {
            // 不存在与不属于本租户同一个 404：403 会确认"这条日志存在"， 而日志 id 是自增的、可枚举
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "日志不存在：" + id);
        }
        return toDetailDTO(detail);
    }

    /** 详情 VO → DTO。 */
    private QueryLogViewDTO toDetailDTO(QueryLogDetailVO detail) {
        return QueryLogViewDTO.builder()
                .id(detail.getId())
                .datasetCode(detail.getDatasetCode())
                .question(detail.getQuestion())
                .outcome(detail.getOutcome())
                .stage(detail.getStage())
                .error(detail.getError())
                .metric(detail.getMetric())
                .channel(detail.getChannel())
                .sql(detail.getSqlText())
                .sqlParams(detail.getSqlParams())
                .ir(detail.getIr())
                .modelVersion(detail.getModelVersion())
                .modelMode(detail.getModelMode())
                .rounds(detail.getRounds())
                .rowCount(detail.getRowCount())
                .elapsedMs(detail.getElapsedMs())
                .cacheHit(detail.getCacheHit())
                .cacheMissReason(detail.getCacheMissReason())
                .clarifyRounds(detail.getClarifyRounds())
                .promptTokens(detail.getPromptTokens())
                .completionTokens(detail.getCompletionTokens())
                .triageStatus(detail.getTriageStatus() == null ? null : detail.getTriageStatus().getCode())
                .triageNote(detail.getTriageNote())
                .createdAt(detail.getCreatedAt() == null ? null : detail.getCreatedAt().format(TIME_FORMAT))
                .build();
    }

    @Override
    public QueryLogViewDTO getLogByTenant(long id, Long actingTenantId) {
        Long tenantId = vip.changpeng.nl2sql.types.common.TenantConstants.actingAs(actingTenantId);
        QueryLogDetailVO detail = queryLogRepository.findDetail(id, tenantId);
        if (detail == null) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "日志不存在：" + id);
        }
        return toDetailDTO(detail);
    }

    @Override
    public Map<String, Object> logStats(String datasetCode, Long actingTenantId, int days) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        List<Map<String, Object>> daily = queryLogRepository.dailyStats(
                dataset.getCode(), dataset.getTenantId(), days);
        List<Map<String, Object>> channels = queryLogRepository.channelStats(
                dataset.getCode(), dataset.getTenantId(), days);

        // 前端直接读 total / channels / clarify / generatedAt 四个键
        long total = 0;
        Map<String, Long> clarify = new LinkedHashMap<>();
        for (Map<String, Object> row : daily) {
            Object v = row.get("total");
            if (v instanceof Number n) {
                total += n.longValue();
            }
            Object refused = row.get("refused");
            if (refused instanceof Number n) {
                clarify.merge("refused", n.longValue(), Long::sum);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("channels", channels);
        result.put("clarify", clarify);
        // 生成时间让前端能显示"数据截至"，而不是让人以为是实时的
        result.put("generatedAt", java.time.LocalDateTime.now().format(TIME_FORMAT));
        result.put("daily", daily);
        return result;
    }

    // 指标辅助

    @Override
    public List<Map<String, Object>> metricFeedback(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        // 真实 join 统计：query_log.metric × query_feedback.verdict
        String sql = "SELECT l.metric, f.verdict, count(*) AS cnt "
                + "FROM query_log l JOIN query_feedback f ON f.query_log_id = l.id "
                + "WHERE l.dataset_id = ? AND l.tenant_id = ? "
                + "AND l.metric IS NOT NULL "
                + "AND f.verdict IN ('WRONG_ANSWER','WRONG_CALIBER') "
                + "GROUP BY 1, 2";
        List<Map<String, Object>> rows = queryRows(sql, dataset.getCode(), dataset.getTenantId());
        // 按 metric 归并
        Map<String, Map<String, Object>> byMetric = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String metric = String.valueOf(row.get("metric"));
            String verdict = String.valueOf(row.get("verdict"));
            long cnt = ((Number) row.get("cnt")).longValue();
            Map<String, Object> agg = byMetric.computeIfAbsent(metric, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("metric", k);
                m.put("wrongAnswer", 0L);
                m.put("wrongCaliber", 0L);
                m.put("total", 0L);
                return m;
            });
            if ("WRONG_ANSWER".equals(verdict)) {
                agg.put("wrongAnswer", cnt);
            } else {
                agg.put("wrongCaliber", cnt);
            }
            agg.put("total", ((Long) agg.get("total")) + cnt);
        }
        return new ArrayList<>(byMetric.values());
    }

    @Override
    public Map<String, Object> filterSuggestions(String datasetCode, Long actingTenantId, String metricCode) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaSnapshotDTO snap = snapshotCase.load(datasetCode, actingTenantId);

        MetaSnapshotDTO.Metric target = null;
        for (MetaSnapshotDTO.Metric metric : snap.getMetrics()) {
            if (metric.getCode() != null && metric.getCode().equals(metricCode)) {
                target = metric;
                break;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("metric", metricCode);
        if (target == null) {
            result.put("baseFilter", null);
            result.put("suggestions", List.of());
            result.put("note", "指标不存在：" + metricCode);
            return result;
        }
        result.put("baseFilter", target.getBaseFilter());

        // 启发式：同依赖表的其他指标用了什么 baseFilter
        List<String> requires = target.getRequires() == null ? List.of() : target.getRequires();
        Map<String, Integer> usage = new LinkedHashMap<>();
        for (MetaSnapshotDTO.Metric other : snap.getMetrics()) {
            if (other.getCode() == null || other.getCode().equals(metricCode)) {
                continue;
            }
            String filter = StringUtils.trimToNull(other.getBaseFilter());
            if (filter == null) {
                continue;
            }
            List<String> otherRequires = other.getRequires() == null ? List.of() : other.getRequires();
            // 有共同依赖表才算"同类"：不同表的过滤条件多半不通用
            boolean sameTable = !requires.isEmpty()
                    && otherRequires.stream().anyMatch(requires::contains);
            if (sameTable) {
                usage.merge(filter, 1, Integer::sum);
            }
        }
        List<Map<String, Object>> suggestions = new ArrayList<>();
        String own = StringUtils.trimToNull(target.getBaseFilter());
        usage.forEach((filter, count) -> {
            if (filter.equals(own)) {
                return;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("filter", filter);
            item.put("usedBy", count);
            item.put("reason", "同表的 " + count + " 个指标都加了这条过滤，它可能也是必需的");
            suggestions.add(item);
        });
        result.put("suggestions", suggestions);
        if (suggestions.isEmpty()) {
            result.put("note", "没有可参考的同类指标，无法给出建议");
        }
        return result;
    }

    /** 跑一条返回多行的查询。 */
    private List<Map<String, Object>> queryRows(String sql, Object... params) {
        List<Map<String, Object>> out = new ArrayList<>();
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                java.sql.ResultSetMetaData meta = rs.getMetaData();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    out.add(row);
                }
            }
        } catch (java.sql.SQLException e) {
            // 辅助接口失败不该阻断页面：返回空，前端显示"暂无"
            log.warn("指标辅助查询失败（按空处理）: {}", e.getMessage());
        }
        return out;
    }

    // 映射

    private ExampleViewDTO toExampleDTO(IExampleRepository.ExampleEntity entity) {
        return ExampleViewDTO.builder()
                .id(entity.getId())
                .datasetCode(entity.getDatasetCode())
                .kind(entity.getKind())
                .question(entity.getQuestion())
                .metric(entity.getMetric())
                .tags(entity.getTags())
                .ir(entity.getIr())
                .sqlText(entity.getSqlText())
                .source(entity.getSource())
                .sourceLogId(entity.getSourceLogId())
                .enabled(entity.getEnabled())
                .ord(entity.getOrd())
                .build();
    }

    /** 列表行 → DTO。 */
    private QueryLogViewDTO toLogDTO(QueryLogBriefVO row) {
        return QueryLogViewDTO.builder()
                .id(row.getId())
                .datasetCode(row.getDatasetCode())
                .question(row.getQuestion())
                .outcome(row.getOutcome())
                .stage(row.getStage())
                .error(row.getError())
                .metric(row.getMetric())
                .triageStatus(row.getTriageStatus() == null ? null : row.getTriageStatus().getCode())
                .triageNote(row.getTriageNote())
                .createdAt(row.getCreatedAt() == null ? null : row.getCreatedAt().format(TIME_FORMAT))
                .build();
    }
}
