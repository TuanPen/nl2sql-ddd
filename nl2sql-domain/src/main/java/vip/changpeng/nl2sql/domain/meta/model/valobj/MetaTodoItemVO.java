package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一类待办：阻断项或建议项。 */
@Data
@Builder
public class MetaTodoItemVO {

    /** 指纹。 */
    private String key;

    /** 一句话标题 */
    private String label;

    /** 为什么重要；讲清后果而不是重复标题 */
    private String detail;

    /** 这一类共有多少条 */
    private int count;

    /** 具体对象：列用 table.column、指标用 code、关系用 l.r>r.r */
    private List<String> keys;

    /** 前端跳工作台时带的筛选值；阻断项为 null */
    private String filter;

    /** 是否阻断：阻断项是"现在根本不能用"，混进几百条建议里会被埋掉 */
    private boolean blocker;
}
