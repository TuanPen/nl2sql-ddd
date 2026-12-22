package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.SelfHealResultVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;

import java.util.List;

/** IR 自愈：把校验问题回灌模型，让它自己改。 */
public interface IIrSelfHealService {

    /** 尝试修复。 */
    SelfHealResultVO heal(String question, RecallResultVO recall, SemanticModelAggregate model,
                          List<LlmMessageVO> firstMessages, String rawOutput, List<IrIssueVO> issues);
}
