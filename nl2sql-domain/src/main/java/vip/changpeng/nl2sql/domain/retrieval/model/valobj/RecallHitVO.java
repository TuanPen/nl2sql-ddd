package vip.changpeng.nl2sql.domain.retrieval.model.valobj;

import lombok.Builder;
import lombok.Data;

/** 一条召回命中。 */
@Data
@Builder
public class RecallHitVO {

    /** 命中对象的标识：表名 / 表.列 / 指标 code */
    private String refKey;

    /** 命中对象类型 */
    private ChunkTypeEnumVO chunkType;

    /** 综合得分；越大越相关 */
    private double score;

    /** 命中方式：keyword / vector / metric-requires / fallback */
    private String matchedBy;

    public boolean byVector() {
        return "vector".equals(matchedBy);
    }
}
