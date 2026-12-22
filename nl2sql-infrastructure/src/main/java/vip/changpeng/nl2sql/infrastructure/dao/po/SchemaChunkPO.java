package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/** 索引块持久化对象。 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SchemaChunkPO {

    private Long id;

    /** 数据集编码，对应 schema_chunk.dataset_id */
    private String datasetId;

    /** 块类型：TABLE / COLUMN / METRIC / RELATION */
    private String chunkType;

    /** 对象标识，与 dataset_id 组成唯一键 */
    private String refKey;

    /** 可检索文本 */
    private String content;

    /** 向量文本形式，仅写入时使用 */
    private String embedding;

    /** 建索引时的 embedding 模式 */
    private String indexVersion;

    /** 租户 id（审计用） */
    private Long tenantId;

    private OffsetDateTime updatedAt;

    /** 相似度得分，仅检索语句回填，不落库 */
    private Double score;
}
