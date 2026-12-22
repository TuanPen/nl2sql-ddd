package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一个数据集的计划缓存现状。 */
@Data
@Builder
public class DatasetCacheStatusDTO {

    private String datasetCode;

    /** 当前语义层指纹。 */
    private String semanticDigest;

    private int total;

    private int active7d;

    private int active30d;

    /** 已作废（指纹与当前不一致）但仍留在表里的行数 */
    private int stale;

    /** 作废条目里最近用过的几条，按最后使用时间倒序 */
    private List<CacheStatusQuestionDTO> staleQuestions;
}
