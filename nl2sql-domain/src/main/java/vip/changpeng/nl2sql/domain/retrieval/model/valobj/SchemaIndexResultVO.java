package vip.changpeng.nl2sql.domain.retrieval.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 索引重建结果。 */
@Getter
@AllArgsConstructor
public class SchemaIndexResultVO {

    /** 建了多少块 */
    private final int chunkCount;

    /** 写入的索引版本（embedding 模式） */
    private final String indexVersion;

    /** 向量维度，与 DDL 对不上时会在这里体现 */
    private final int dimension;

    /** 过程说明 */
    private final String note;
}
