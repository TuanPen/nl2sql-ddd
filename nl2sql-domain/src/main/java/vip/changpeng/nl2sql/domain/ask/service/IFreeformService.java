package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 通道 B：语义层没覆盖的问题，让模型直接写一条只读 SQL。 */
public interface IFreeformService {

    /** 当前能不能走 B：配置打开 且 接了真实模型。 */
    boolean available();

    /** 生成一条候选 SQL，或给出澄清问题，或如实拒答。 */
    FreeformOutcomeVO propose(FreeformRequestVO request, SemanticModelAggregate model);
}
