package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 索引重建结果。 */
@Data
@Builder
public class DatasetReindexDTO {

    private String datasetCode;

    /** 是否真的重建了；false 表示被自检拦下，索引保持原样 */
    private boolean indexed;

    /** 重建后的块数（未重建时为现有块数） */
    private int chunkCount;

    /** 写入的索引版本，形如 dashscope:text-embedding-v3 或 hash */
    private String indexVersion;

    /** 向量维度；与 DDL 对不上时会在这里体现。 */
    private Integer dimension;

    private long tookMillis;

    private int warnCount;

    private List<MetaIssueDTO> issues;

    private String note;
}
