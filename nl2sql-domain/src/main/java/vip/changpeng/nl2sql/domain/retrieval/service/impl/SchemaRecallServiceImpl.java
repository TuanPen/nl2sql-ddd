package vip.changpeng.nl2sql.domain.retrieval.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.ITermLookupPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.types.common.RecallConstants;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vip.changpeng.nl2sql.types.common.Identifiers;

/** 召回实现：关键词打底 + 向量补泛化 + 指标依赖补表。 */
@Service
public class SchemaRecallServiceImpl implements IRecallService {

    private static final Logger log = LoggerFactory.getLogger(SchemaRecallServiceImpl.class);

    /** 单字业务名（如「额」）会命中所有问句，长度不足 2 的关键词直接忽略 */
    private static final int MIN_KEYWORD_LENGTH = 2;

    /** 一次召回最多扩展 6 个词典词：拼太长会把关键词召回稀释成"什么都沾点边" */
    private static final int MAX_TERM_EXPANSIONS = 6;

    private final IEmbeddingPort embeddingPort;
    private final ISchemaChunkRepository chunkRepository;
    private final ITermLookupPort termLookup;

    public SchemaRecallServiceImpl(IEmbeddingPort embeddingPort, ISchemaChunkRepository chunkRepository,
                                   ITermLookupPort termLookup) {
        this.embeddingPort = embeddingPort;
        this.chunkRepository = chunkRepository;
        this.termLookup = termLookup;
    }

    @Override
    public RecallResultVO recall(String question, SemanticModelAggregate model) {
        if (model == null || model.isEmpty() || StringUtils.isBlank(question)) {
            return RecallResultVO.empty(embeddingPort.mode(), "语义层为空或问句为空，无法召回");
        }

        List<String> notes = new ArrayList<>();
        Map<String, Double> tableScores = new LinkedHashMap<>();
        Map<String, RecallHitVO> hits = new LinkedHashMap<>();
        String normalized = question.toLowerCase(Locale.ROOT);

        // 词典扩展只改「检索文本」，用户原话仍原样发给模型、写进 query_log。
        String expanded = expandTerms(normalized, model, notes);
        keywordPass(expanded, model, tableScores, hits);
        boolean keywordHit = !hits.isEmpty();
        notes.add("关键词命中 " + hits.size() + " 个对象");

        double topVectorScore = vectorPass(question, model, tableScores, hits, notes);
        boolean vectorUsed = !Double.isNaN(topVectorScore);
        expandMetricRequires(model, tableScores, hits);

        List<String> tables = orderTables(tableScores, model);
        boolean fallback = false;
        if (tables.isEmpty()) {
            tables = fallbackTables(model);
            fallback = true;
            notes.add("关键词与向量都没命中，退化为按顺序取 " + tables.size() + " 张可查表");
        }

        boolean confidence = keywordHit
                || (!Double.isNaN(topVectorScore)
                && topVectorScore >= RecallConstants.VECTOR_CONFIDENT_SCORE);
        if (!confidence && !fallback) {
            // 低置信不是"没结果"：返回的表是勉强凑出来的。
            notes.add("召回置信度不足：关键词没有命中，向量最高分 "
                    + (Double.isNaN(topVectorScore) ? "无（向量通道未启用）"
                    : String.format(Locale.ROOT, "%.4f", topVectorScore))
                    + " 低于置信门槛 " + RecallConstants.VECTOR_CONFIDENT_SCORE
                    + "，语义层可能不覆盖该问题");
        }

        boolean scopeTooWide = tables.size() > RecallConstants.SCOPE_WIDE_TABLE_THRESHOLD;
        if (scopeTooWide) {
            notes.add("命中表 " + tables.size() + " 张，超过阈值 "
                    + RecallConstants.SCOPE_WIDE_TABLE_THRESHOLD + "，判定为范围过宽");
        }

        log.debug("召回完成: tables={} hits={} vectorUsed={} fallback={} confidence={}",
                tables, hits.size(), vectorUsed, fallback, confidence);
        return new RecallResultVO(tables, sortedHits(hits), vectorUsed, embeddingPort.mode(),
                fallback, scopeTooWide, confidence, notes);
    }

    // 业务词典扩展

    /** 把用户口语里出现的词典词，翻译成语义层的规范叫法后追加到检索文本。 */
    private String expandTerms(String normalized, SemanticModelAggregate model, List<String> notes) {
        List<ITermLookupPort.TermHit> terms;
        try {
            terms = termLookup.enabled(model.getDatasetCode());
        } catch (RuntimeException e) {
            log.debug("业务词典不可用，跳过词扩展: {}", e.getMessage());
            return normalized;
        }
        if (terms == null || terms.isEmpty()) {
            return normalized;
        }
        StringBuilder text = new StringBuilder(normalized);
        int applied = 0;
        for (ITermLookupPort.TermHit hit : terms) {
            if (applied >= MAX_TERM_EXPANSIONS) {
                break;
            }
            String word = hit.getTerm() == null ? "" : hit.getTerm().toLowerCase(Locale.ROOT);
            if (word.length() < MIN_KEYWORD_LENGTH || !normalized.contains(word)) {
                continue;
            }
            String label = termLabel(hit, model);
            if (StringUtils.isBlank(label)) {
                // 词指向的对象已经被删了：跳过而不是把 ref 原文塞进检索文本， 那会把一个不存在的业务名当成命中依据
                continue;
            }
            String lower = label.toLowerCase(Locale.ROOT);
            if (text.indexOf(lower) >= 0) {
                continue;
            }
            text.append(' ').append(lower);
            applied++;
        }
        if (applied > 0) {
            notes.add("按业务词典识别 " + applied + " 个口语说法，已扩展检索文本");
        }
        return text.toString();
    }

    /** 词条目标在当前语义层里的业务名；目标已删时返回 null */
    private String termLabel(ITermLookupPort.TermHit hit, SemanticModelAggregate model) {
        String ref = hit.getTargetRef();
        String type = hit.getTargetType();
        if (StringUtils.isBlank(ref) || StringUtils.isBlank(type)) {
            return null;
        }
        if ("METRIC".equals(type)) {
            return model.findMetric(ref)
                    .map(m -> StringUtils.defaultIfBlank(m.getBizName(), m.getCode())).orElse(null);
        }
        if ("TABLE".equals(type)) {
            return model.findTable(ref)
                    .map(t -> StringUtils.defaultIfBlank(t.getBizName(), t.getName())).orElse(null);
        }
        if ("COLUMN".equals(type)) {
            // 三段标识符：表名可能自带 schema，切分只走 lastIndexOf 版本
            String tablePart = Identifiers.tablePart(ref);
            String columnPart = Identifiers.columnPart(ref);
            return model.findColumn(ref)
                    .or(() -> model.findColumn(tablePart, columnPart))
                    .map(c -> StringUtils.defaultIfBlank(c.getBizName(), c.getName()))
                    .orElse(null);
        }
        return null;
    }

    // 关键词

    /** 关键词命中：指标（业务名/同义词/code）、表（业务名/别名/表名）、列（业务名/别名）。 */
    private void keywordPass(String question, SemanticModelAggregate model,
                             Map<String, Double> tableScores, Map<String, RecallHitVO> hits) {
        for (MetaMetricEntity metric : model.getMetrics()) {
            if (containsAny(question, metric.getCode(), metric.getBizName(), metric.getAliases())) {
                addHit(hits, metric.getCode(), ChunkTypeEnumVO.METRIC,
                        RecallConstants.KEYWORD_EXACT_SCORE, "keyword");
            }
        }

        for (MetaTableEntity table : model.retrievableTables()) {
            if (containsAny(question, table.getName(), table.getBizName(), table.getAliases())) {
                raise(tableScores, table.getName(), RecallConstants.KEYWORD_EXACT_SCORE);
                addHit(hits, table.getName(), ChunkTypeEnumVO.TABLE,
                        RecallConstants.KEYWORD_EXACT_SCORE, "keyword");
            }
            for (MetaColumnEntity column : table.getColumns()) {
                if (Boolean.FALSE.equals(column.getQueryable()) || column.isSensitive(table)) {
                    continue;
                }
                if (containsAny(question, column.getBizName(), column.getAliases())) {
                    addHit(hits, column.qualifiedName(), ChunkTypeEnumVO.COLUMN,
                            RecallConstants.KEYWORD_PARTIAL_SCORE, "keyword");
                    raise(tableScores, table.getName(), RecallConstants.KEYWORD_PARTIAL_SCORE);
                }
            }
        }
    }

    // 向量

    /** 向量召回。 */
    private double vectorPass(String question, SemanticModelAggregate model,
                              Map<String, Double> tableScores, Map<String, RecallHitVO> hits,
                              List<String> notes) {
        String datasetCode = model.getDatasetCode();
        String indexVersion;
        try {
            indexVersion = chunkRepository.currentIndexVersion(datasetCode);
        } catch (RuntimeException e) {
            // 索引表读不到（没建表/权限）不该让问答整体失败，退化为关键词召回
            log.warn("读取索引版本失败，跳过向量召回: {}", e.getMessage());
            notes.add("读取索引版本失败，已跳过向量召回");
            return Double.NaN;
        }
        if (indexVersion == null) {
            notes.add("该数据集还没有索引，仅用关键词召回");
            return Double.NaN;
        }
        if (!indexVersion.equals(embeddingPort.mode())) {
            // 真实向量与哈希向量不在同一空间，混着比只会捞回噪声且不报错
            notes.add("索引模式为 " + indexVersion + "，当前 embedding 为 " + embeddingPort.mode()
                    + "，已跳过向量召回（重建索引可恢复）");
            return Double.NaN;
        }

        float[] queryVector;
        try {
            queryVector = embeddingPort.embed(question);
        } catch (RuntimeException e) {
            log.warn("查询向量化失败，跳过向量召回: {}", e.getMessage());
            notes.add("查询向量化失败，已跳过向量召回");
            return Double.NaN;
        }
        if (queryVector == null || queryVector.length != embeddingPort.dimension()) {
            notes.add("向量维度不符（期望 " + embeddingPort.dimension() + "），已跳过向量召回");
            return Double.NaN;
        }

        List<SchemaChunkEntity> chunks;
        try {
            chunks = chunkRepository.searchByVector(datasetCode, queryVector,
                    RecallConstants.VECTOR_TOP_K, RecallConstants.VECTOR_MIN_SCORE);
        } catch (RuntimeException e) {
            log.warn("向量检索失败，跳过向量召回: {}", e.getMessage());
            notes.add("向量检索失败，已跳过向量召回");
            return Double.NaN;
        }
        if (chunks.isEmpty()) {
            notes.add("向量检索没有达到相似度下限的块");
            return 0.0;
        }

        // 相对截断：绝对阈值管不住"整批偏低但有一个明显更高"。
        double topScore = chunks.stream().mapToDouble(SchemaRecallServiceImpl::scoreOf).max().orElse(0.0);
        double cutoff = Math.max(RecallConstants.VECTOR_MIN_SCORE,
                topScore * RecallConstants.VECTOR_RELATIVE_RATIO);
        List<SchemaChunkEntity> admitted = chunks.stream()
                .filter(chunk -> scoreOf(chunk) >= cutoff)
                .toList();
        if (admitted.size() < chunks.size()) {
            notes.add(String.format(Locale.ROOT, "相对截断丢弃 %d 个低分块（门槛 %.4f，最高分 %.4f）",
                    chunks.size() - admitted.size(), cutoff, topScore));
        }

        int used = 0;
        for (SchemaChunkEntity chunk : admitted) {
            ChunkTypeEnumVO type = chunk.chunkTypeEnum();
            if (type == null) {
                continue;
            }
            double score = scoreOf(chunk);
            switch (type) {
                case TABLE -> {
                    raise(tableScores, chunk.getRefKey(), score * 0.9);
                    addHit(hits, chunk.getRefKey(), ChunkTypeEnumVO.TABLE, score, "vector");
                    used++;
                }
                case COLUMN -> {
                    String table = tableOf(chunk.getRefKey());
                    if (StringUtils.isNotBlank(table)) {
                        raise(tableScores, table, score * 0.8);
                    }
                    addHit(hits, chunk.getRefKey(), ChunkTypeEnumVO.COLUMN, score, "vector");
                    used++;
                }
                case METRIC -> {
                    addHit(hits, chunk.getRefKey(), ChunkTypeEnumVO.METRIC, score, "vector");
                    used++;
                }
                case RELATION -> {
                    // 关系块只用来补两侧的表，不作为命中对象对外暴露
                    String ref = chunk.getRefKey();
                    int arrow = ref.indexOf("->");
                    if (arrow > 0) {
                        raise(tableScores, tableOf(ref.substring(0, arrow)), score * 0.5);
                        raise(tableScores, tableOf(ref.substring(arrow + 2)), score * 0.5);
                    }
                }
            }
        }
        notes.add(String.format(Locale.ROOT, "向量召回 %d 个块命中（候选 %d，最高分 %.4f）",
                used, chunks.size(), topScore));
        return topScore;
    }

    /** 相似度由仓储从 pgvector 结果里带回来；缺失时按"刚过门槛"处理，不放大成满分 */
    private static double scoreOf(SchemaChunkEntity chunk) {
        return chunk.getScore() == null ? RecallConstants.VECTOR_MIN_SCORE : chunk.getScore();
    }

    // 指标依赖

    /** 命中指标的依赖表要一并进范围。 */
    private void expandMetricRequires(SemanticModelAggregate model, Map<String, Double> tableScores,
                                      Map<String, RecallHitVO> hits) {
        Set<String> metrics = new LinkedHashSet<>();
        hits.values().stream()
                .filter(hit -> ChunkTypeEnumVO.METRIC == hit.getChunkType())
                .forEach(hit -> metrics.add(hit.getRefKey()));
        if (metrics.isEmpty()) {
            return;
        }
        for (String table : model.tablesRequiredBy(List.copyOf(metrics))) {
            raise(tableScores, table, RecallConstants.KEYWORD_PARTIAL_SCORE * 0.9);
        }
    }

    // 收尾

    /** 按得分降序排表，并剔除不可检索的表（指标依赖里可能引用到敏感表）。 */
    private List<String> orderTables(Map<String, Double> tableScores, SemanticModelAggregate model) {
        Set<String> allowed = new LinkedHashSet<>();
        model.retrievableTables().forEach(table -> allowed.add(table.getName().toLowerCase(Locale.ROOT)));

        return tableScores.entrySet().stream()
                .filter(entry -> allowed.contains(entry.getKey().toLowerCase(Locale.ROOT)))
                .sorted((left, right) -> Double.compare(right.getValue(), left.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }

    private List<String> fallbackTables(SemanticModelAggregate model) {
        return model.retrievableTables().stream()
                .map(MetaTableEntity::getName)
                .limit(RecallConstants.FALLBACK_TABLE_LIMIT)
                .toList();
    }

    private List<RecallHitVO> sortedHits(Map<String, RecallHitVO> hits) {
        return hits.values().stream()
                .sorted((left, right) -> Double.compare(right.getScore(), left.getScore()))
                .toList();
    }

    private void addHit(Map<String, RecallHitVO> hits, String refKey, ChunkTypeEnumVO type,
                        double score, String matchedBy) {
        if (StringUtils.isBlank(refKey)) {
            return;
        }
        String key = type.name() + ":" + refKey;
        RecallHitVO existing = hits.get(key);
        if (existing == null || score > existing.getScore()) {
            hits.put(key, RecallHitVO.builder()
                    .refKey(refKey).chunkType(type).score(score).matchedBy(matchedBy).build());
        }
    }

    private void raise(Map<String, Double> scores, String key, double score) {
        if (StringUtils.isBlank(key)) {
            return;
        }
        scores.merge(key, score, Math::max);
    }

    /** 两个固定名 + 一组别名，任一命中即可。 */
    private boolean containsAny(String question, String first, String second, List<String> aliases) {
        return matches(question, first) || matches(question, second) || anyAliasMatches(question, aliases);
    }

    /** 单个固定名 + 一组别名（列没有"编码"这一层，只有业务名与别名）。 */
    private boolean containsAny(String question, String single, List<String> aliases) {
        return matches(question, single) || anyAliasMatches(question, aliases);
    }

    private boolean anyAliasMatches(String question, List<String> aliases) {
        return aliases != null && aliases.stream().anyMatch(alias -> matches(question, alias));
    }

    /** 单个词是否命中；太短的词直接忽略，避免「额」命中所有问句。 */
    private boolean matches(String question, String candidate) {
        if (StringUtils.isBlank(candidate) || candidate.trim().length() < MIN_KEYWORD_LENGTH) {
            return false;
        }
        return question.contains(candidate.trim().toLowerCase(Locale.ROOT));
    }

    /** 取字段的宿主表。 */
    private String tableOf(String qualified) {
        if (StringUtils.isBlank(qualified)) {
            return null;
        }
        String table = Identifiers.tablePart(qualified);
        return StringUtils.isBlank(table) ? qualified : table;
    }
}
