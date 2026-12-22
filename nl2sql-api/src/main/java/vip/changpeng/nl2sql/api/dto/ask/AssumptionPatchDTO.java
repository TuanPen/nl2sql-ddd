package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Data;

/** 用户对模型某一条假设的改写。 */
@Data
public class AssumptionPatchDTO {

    /** 被修正的那条假设原文（与确认卡 assumptions 里的一条逐字一致） */
    private String assumption;

    /** 用户给出的新口径（自由文本，不强制从候选中选） */
    private String value;
}
