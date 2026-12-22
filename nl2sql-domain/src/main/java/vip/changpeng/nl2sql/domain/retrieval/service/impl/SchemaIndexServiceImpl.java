package vip.changpeng.nl2sql.domain.retrieval.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.SchemaIndexResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.ISchemaIndexService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 索引重建：把语义层切成可检索的块，向量化后整体替换。 */
@Service
public class SchemaIndexServiceImpl implements ISchemaIndexService {

    private static final Logger log = LoggerFactory.getLogger(SchemaIndexServiceImpl.class);

    private final IEmbeddingPort embeddingPort;
    private final ISchemaChunkRepository chunkRepository;

    public SchemaIndexServiceImpl(IEmbeddingPort embeddingPort, ISchemaChunkRepository chunkRepository) {
        this.embeddingPort = embeddingPort;
        this.chunkRepository = chunkRepository;
    }

    @Override
    public SchemaIndexResultVO rebuild(SemanticModelAggregate model, Long tenantId) {
        if (model == null || model.isEmpty()) {
            chunkRepository.replaceAll(model == null ? "" : model.getDatasetCode(), tenantId,
                    embeddingPort.mode(), List.of());
            return new SchemaIndexResultVO(0, embeddingPort.mode(), embeddingPort.dimension(),
                    "语义层为空，已清空索引");
        }

        List<SchemaChunkEntity> chunks = buildChunks(model);
        List<float[]> vectors = embeddingPort.embedAll(chunks.stream().map(SchemaChunkEntity::getContent).toList());
        if (vectors.size() != chunks.size()) {
            // 条数不一致时宁可整批失败也不写半份索引：半份索引会让召回漏掉一部分表，且不报错
            throw new IllegalStateException("向量化返回条数与块数不一致: "
                    + vectors.size() + " != " + chunks.size());
        }
        for (int i = 0; i < chunks.size(); i++) {
            chunks.get(i).setEmbedding(vectors.get(i));
            chunks.get(i).setIndexVersion(embeddingPort.mode());
        }

        chunkRepository.replaceAll(model.getDatasetCode(), tenantId, embeddingPort.mode(), chunks);
        log.info("索引重建完成: dataset={} chunks={} mode={}", model.getDatasetCode(), chunks.size(),
                embeddingPort.mode());
        return new SchemaIndexResultVO(chunks.size(), embeddingPort.mode(), embeddingPort.dimension(),
                "已写入 " + chunks.size() + " 个块");
    }

    /** 语义层 → 索引块。 */
    private List<SchemaChunkEntity> buildChunks(SemanticModelAggregate model) {
        List<SchemaChunkEntity> chunks = new ArrayList<>();
        List<MetaTableEntity> tables = model.retrievableTables();

        for (MetaTableEntity table : tables) {
            chunks.add(chunk(model, ChunkTypeEnumVO.TABLE, table.getName(), tableContent(table)));
            for (MetaColumnEntity column : table.getColumns()) {
                if (Boolean.FALSE.equals(column.getQueryable()) || column.isSensitive(table)) {
                    continue;
                }
                chunks.add(chunk(model, ChunkTypeEnumVO.COLUMN, column.qualifiedName(),
                        columnContent(column)));
            }
        }

        for (MetaMetricEntity metric : model.getMetrics()) {
            // 指标字段是自由文本，只能要求它至少可被解析；依赖表不在可检索集合里时不建块， 否则会召回一个查不了的指标
            if (StringUtils.isBlank(metric.getCode())) {
                continue;
            }
            chunks.add(chunk(model, ChunkTypeEnumVO.METRIC, metric.getCode(), metricContent(metric)));
        }

        for (MetaRelationEntity relation : model.getRelations()) {
            chunks.add(chunk(model, ChunkTypeEnumVO.RELATION, relationRef(relation), relationContent(relation)));
        }
        return chunks;
    }

    private SchemaChunkEntity chunk(SemanticModelAggregate model, ChunkTypeEnumVO type,
                                   String refKey, String content) {
        return SchemaChunkEntity.builder()
                .datasetCode(model.getDatasetCode())
                .chunkType(type.getCode())
                .refKey(refKey)
                .content(content)
                .build();
    }

    private String tableContent(MetaTableEntity table) {
        StringBuilder text = new StringBuilder("表 ").append(table.getName());
        appendIfPresent(text, table.getBizName());
        appendIfPresent(text, table.getDescription());
        appendIfPresent(text, table.getGrain());
        if (table.getAliases() != null && !table.getAliases().isEmpty()) {
            text.append(" 别名 ").append(String.join(" ", table.getAliases()));
        }
        return text.toString();
    }

    private String columnContent(MetaColumnEntity column) {
        StringBuilder text = new StringBuilder("列 ").append(column.qualifiedName());
        appendIfPresent(text, column.getBizName());
        appendIfPresent(text, column.getDescription());
        if (column.getOptions() != null && !column.getOptions().isEmpty()) {
            text.append(" 取值 ");
            column.getOptions().forEach((code, label) -> text.append(code).append('=').append(label).append(' '));
        }
        if (column.getSampleValues() != null && !column.getSampleValues().isEmpty()) {
            text.append(" 示例 ").append(String.join(" ", column.getSampleValues()));
        }
        if (column.getAliases() != null && !column.getAliases().isEmpty()) {
            text.append(" 别名 ").append(String.join(" ", column.getAliases()));
        }
        return text.toString();
    }

    private String metricContent(MetaMetricEntity metric) {
        StringBuilder text = new StringBuilder("指标 ").append(metric.getCode());
        appendIfPresent(text, metric.getBizName());
        appendIfPresent(text, metric.getDescription());
        if (metric.getCaliber() != null) {
            appendIfPresent(text, metric.getCaliber().getCaliberDesc());
        }
        if (metric.getAliases() != null && !metric.getAliases().isEmpty()) {
            // 同义词是召回的主力：用户几乎不会用指标 code 提问
            text.append(" 同义词 ").append(String.join(" ", metric.getAliases()));
        }
        if (metric.getRequires() != null && !metric.getRequires().isEmpty()) {
            text.append(" 依赖表 ").append(String.join(" ", metric.getRequires()));
        }
        return text.toString();
    }

    private String relationContent(MetaRelationEntity relation) {
        return "关系 " + relation.getLeftTable() + "." + relation.getLeftColumn()
                + " 关联 " + relation.getRightTable() + "." + relation.getRightColumn()
                + (relation.getRelType() == null ? "" : " " + relation.getRelType().getInfo())
                + (StringUtils.isBlank(relation.getDescription()) ? "" : " " + relation.getDescription());
    }

    /** 关系块的 refKey：两侧全限定，天然唯一 */
    private String relationRef(MetaRelationEntity relation) {
        return (relation.getLeftTable() + "." + relation.getLeftColumn() + "->"
                + relation.getRightTable() + "." + relation.getRightColumn()).toLowerCase(Locale.ROOT);
    }

    private void appendIfPresent(StringBuilder text, String value) {
        if (StringUtils.isNotBlank(value)) {
            text.append(' ').append(value);
        }
    }
}
