package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 把一句自然语言变成可执行计划（IR），带缓存。 */
public interface IIrPlanService {

    /** 生成计划。 */
    IrPlanVO plan(String question, SemanticModelAggregate model, Long tenantId);

    /** 淘汰这次计划对应的缓存条目。 */
    void invalidate(IrPlanVO plan);
}
