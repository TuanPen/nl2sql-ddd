package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;
import vip.changpeng.nl2sql.types.common.RecallConstants;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 索引块仓储的集成测试：真实 PostgreSQL + pgvector。 */
@SpringBootTest
@Transactional
class SchemaChunkRepositoryTest {

    private static final String DATASET = "test-recall";

    @Resource
    private ISchemaChunkRepository schemaChunkRepository;

    /** 在第 index 维放 1.0 的单位向量：不同维度的向量余弦相似度为 0 */
    private float[] unitVector(int index) {
        float[] vector = new float[RecallConstants.EMBEDDING_DIMENSION];
        vector[index] = 1.0f;
        return vector;
    }

    private SchemaChunkEntity chunk(String refKey, String type, float[] vector) {
        return SchemaChunkEntity.builder()
                .datasetCode(DATASET)
                .chunkType(type)
                .refKey(refKey)
                .content("内容 " + refKey)
                .embedding(vector)
                .build();
    }

    @Test
    @DisplayName("向量检索：距离近的排前面，低于阈值的被 SQL 侧过滤掉")
    void searchOrdersByDistanceAndFiltersByThreshold() {
        schemaChunkRepository.replaceAll(DATASET, 0L, "hash", List.of(
                chunk("t_order", "TABLE", unitVector(0)),
                chunk("t_customer", "TABLE", unitVector(1)),
                chunk("t_order.amount", "COLUMN", unitVector(2))));

        List<SchemaChunkEntity> hits = schemaChunkRepository.searchByVector(
                DATASET, unitVector(0), 10, 0.5);

        assertEquals(1, hits.size(), "只有同向的块应该过阈值");
        assertEquals("t_order", hits.get(0).getRefKey());
        assertTrue(hits.get(0).getScore() > 0.99, "同向向量相似度应接近 1，实际 "
                + hits.get(0).getScore());
    }

    @Test
    @DisplayName("阈值放宽后能取回多个块，且按相似度降序")
    void lowerThresholdReturnsMoreInOrder() {
        float[] similar = new float[RecallConstants.EMBEDDING_DIMENSION];
        similar[0] = 0.8f;
        similar[1] = 0.6f;

        // 与 unitVector(0) 的余弦相似度约 0.99：用于验证"多个块按相似度降序"
        float[] near = new float[RecallConstants.EMBEDDING_DIMENSION];
        near[0] = 0.99f;
        near[1] = 0.14f;

        schemaChunkRepository.replaceAll(DATASET, 0L, "hash", List.of(
                chunk("t_order", "TABLE", unitVector(0)),
                chunk("t_customer", "TABLE", similar),
                chunk("t_item", "TABLE", near)));

        List<SchemaChunkEntity> hits = schemaChunkRepository.searchByVector(
                DATASET, unitVector(0), 10, 0.1);

        assertEquals(3, hits.size());
        assertEquals("t_order", hits.get(0).getRefKey());
        assertEquals("t_item", hits.get(1).getRefKey());
        assertEquals("t_customer", hits.get(2).getRefKey());
        assertTrue(hits.get(0).getScore() > hits.get(1).getScore());
        assertTrue(hits.get(1).getScore() > hits.get(2).getScore());
    }

    @Test
    @DisplayName("全量替换会删掉旧块：语义层删掉的表不能留在索引里被召回")
    void replaceAllRemovesStaleChunks() {
        schemaChunkRepository.replaceAll(DATASET, 0L, "hash", List.of(
                chunk("t_order", "TABLE", unitVector(0)),
                chunk("t_gone", "TABLE", unitVector(1))));
        assertEquals(2, schemaChunkRepository.countByDataset(DATASET));

        schemaChunkRepository.replaceAll(DATASET, 0L, "hash",
                List.of(chunk("t_order", "TABLE", unitVector(0))));

        assertEquals(1, schemaChunkRepository.countByDataset(DATASET));
        assertTrue(schemaChunkRepository.listByDataset(DATASET).stream()
                .noneMatch(row -> "t_gone".equals(row.getRefKey())));
    }

    @Test
    @DisplayName("索引版本按数据集读出；清空后返回 null")
    void indexVersionRoundTrip() {
        assertNull(schemaChunkRepository.currentIndexVersion(DATASET));

        schemaChunkRepository.replaceAll(DATASET, 0L, "dashscope:text-embedding-v3",
                List.of(chunk("t_order", "TABLE", unitVector(0))));
        assertEquals("dashscope:text-embedding-v3", schemaChunkRepository.currentIndexVersion(DATASET));

        schemaChunkRepository.replaceAll(DATASET, 0L, "hash", List.of());
        assertNull(schemaChunkRepository.currentIndexVersion(DATASET));
        assertEquals(0, schemaChunkRepository.countByDataset(DATASET));
    }
}
