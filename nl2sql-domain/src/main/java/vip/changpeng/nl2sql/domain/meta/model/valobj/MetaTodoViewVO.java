package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 待办清单：把"体检页上的几个数字"变成"能点进去处理的条目"。 */
@Data
@Builder
public class MetaTodoViewVO {

    /** 数据集编码 */
    private String dataset;

    /** 阻断项：不解决就用不了 */
    private List<MetaTodoItemVO> blockers;

    /** 建议项 */
    private List<MetaTodoItemVO> items;

    /** 质量摘要 */
    private MetaSummaryVO summary;

    /** 向量索引是否落后于元数据：改完口径没重建索引时召回拿到的还是旧措辞 */
    private boolean indexStale;
}
