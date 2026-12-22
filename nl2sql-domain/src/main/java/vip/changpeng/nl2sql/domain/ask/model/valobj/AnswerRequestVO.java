package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 作答合成的输入。 */
@Getter
@Builder
public class AnswerRequestVO {

    /** 用户原话，答案要能接得上它 */
    private final String question;

    /** 语义层快照：列的业务名、枚举字典、指标单位都从这里取 */
    private final SemanticModelAggregate model;

    /** 路由产物 */
    private final AskOutcomeVO outcome;
}
