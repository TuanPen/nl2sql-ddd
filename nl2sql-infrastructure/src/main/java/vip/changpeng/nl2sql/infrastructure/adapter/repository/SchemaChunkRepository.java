package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;
import vip.changpeng.nl2sql.infrastructure.dao.ISchemaChunkDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.SchemaChunkPO;

import java.util.List;

/** 索引块仓储实现。 */
@Repository
public class SchemaChunkRepository implements ISchemaChunkRepository {

    @Resource
    private ISchemaChunkDao schemaChunkDao;

    @Override
    public List<SchemaChunkEntity> searchByVector(String datasetCode, float[] queryVector,
                                                  int topK, double minScore) {
        return schemaChunkDao.searchByVector(datasetCode, toVectorText(queryVector), topK, minScore)
                .stream()
                .map(this::toEntity)
                .toList();
    }

    @Override
    public List<SchemaChunkEntity> listByDataset(String datasetCode) {
        return schemaChunkDao.listByDataset(datasetCode).stream().map(this::toEntity).toList();
    }

    @Override
    public String currentIndexVersion(String datasetCode) {
        String version = schemaChunkDao.selectIndexVersion(datasetCode);
        // XML 里没建索引时 SELECT 会返回 null，这里统一按"没有索引"处理
        return version == null || version.isBlank() ? null : version;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceAll(String datasetCode, Long tenantId, String indexVersion,
                           List<SchemaChunkEntity> chunks) {
        schemaChunkDao.deleteByDataset(datasetCode);
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        List<SchemaChunkPO> rows = chunks.stream()
                .map(chunk -> SchemaChunkPO.builder()
                        .datasetId(datasetCode)
                        .chunkType(chunk.getChunkType())
                        .refKey(chunk.getRefKey())
                        .content(chunk.getContent())
                        .embedding(chunk.getEmbedding() == null ? null : toVectorText(chunk.getEmbedding()))
                        .indexVersion(indexVersion)
                        .tenantId(tenantId)
                        .build())
                .toList();
        schemaChunkDao.insertBatch(rows);
    }

    @Override
    public int countByDataset(String datasetCode) {
        return schemaChunkDao.countByDataset(datasetCode);
    }

    private SchemaChunkEntity toEntity(SchemaChunkPO po) {
        return SchemaChunkEntity.builder()
                .datasetCode(po.getDatasetId())
                .tenantId(po.getTenantId())
                .chunkType(po.getChunkType())
                .refKey(po.getRefKey())
                .content(po.getContent())
                .indexVersion(po.getIndexVersion())
                .score(po.getScore())
                .build();
    }

    /** float[] → pgvector 字面量。 */
    private String toVectorText(float[] vector) {
        StringBuilder text = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(vector[i]);
        }
        return text.append(']').toString();
    }
}
