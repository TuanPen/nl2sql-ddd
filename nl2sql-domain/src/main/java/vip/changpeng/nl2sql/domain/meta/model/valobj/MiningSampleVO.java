package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

/** 一条可用于挖掘的问答样本：问句 + 当时生成的 SQL + 生成通道。 */
@Data
@Builder
public class MiningSampleVO {

    /** 用户原始问句；用于统计"不同问句数"与给草稿附样本 */
    private String question;

    /** 当时执行的 SQL。 */
    private String sqlText;

    /** 生成通道：freeform = 通道 B（模型直接写 SQL），其余按 ir 处理。 */
    private String channel;
}
