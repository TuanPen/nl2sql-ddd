package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 用户对模型某一条假设的改写（领域入参）。 */
@Getter
@Builder
public class AssumptionPatchVO {

    /** 被修正的假设原文 */
    private final String assumption;

    /** 新口径；为空表示撤销这条修改，不送模型 */
    private final String value;
}
