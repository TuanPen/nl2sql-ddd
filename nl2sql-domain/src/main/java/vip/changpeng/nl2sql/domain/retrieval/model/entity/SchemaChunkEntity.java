package vip.changpeng.nl2sql.domain.retrieval.model.entity;

import lombok.Builder;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import lombok.Data;

/** 索引块：语义层对象的一段可检索文本 + 它的向量。 */
@Data
@Builder
public class SchemaChunkEntity {

    /** 数据集编码 */
    private String datasetCode;

    /** 租户 id，仅作审计；唯一键是 (dataset_code, ref_key) */
    private Long tenantId;

    /** 块类型 */
    private String chunkType;

    /** 对象标识：表名 / 表名.列名 / 指标 code / 左表.左列->右表.右列。 */
    private String refKey;

    /** 可检索文本：业务名、别名、说明、枚举值都揉进来，让自然语言问句能命中 */
    private String content;

    /** 向量；为 null 表示只建了文本块还没向量化 */
    private float[] embedding;

    /** 建索引时使用的 embedding 模式，用于空间一致性校验 */
    private String indexVersion;

    /** 相似度得分： 只在向量检索时由仓储填充 ，不落库。 */
    private Double score;

    /** 块类型枚举；未知类型返回 null（脏数据不该让整批索引加载失败） */
    public ChunkTypeEnumVO chunkTypeEnum() {
        return ChunkTypeEnumVO.getByCode(chunkType);
    }
}
