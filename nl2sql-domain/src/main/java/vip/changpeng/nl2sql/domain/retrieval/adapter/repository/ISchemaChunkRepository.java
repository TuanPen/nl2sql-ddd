package vip.changpeng.nl2sql.domain.retrieval.adapter.repository;

import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;

import java.util.List;

/** 索引块仓储。 */
public interface ISchemaChunkRepository {

    /** 向量检索。 */
    List<SchemaChunkEntity> searchByVector(String datasetCode, float[] queryVector, int topK, double minScore);

    /** 数据集下的全部块（用于重建索引前的比对与调试） */
    List<SchemaChunkEntity> listByDataset(String datasetCode);

    /** 当前索引的构建模式（index_version）。 */
    String currentIndexVersion(String datasetCode);

    /** 全量替换：先删该数据集旧块，再写新块。 */
    void replaceAll(String datasetCode, Long tenantId, String indexVersion, List<SchemaChunkEntity> chunks);

    /** 块数量，用于判断"要不要重建索引" */
    int countByDataset(String datasetCode);
}
