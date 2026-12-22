package vip.changpeng.nl2sql.domain.llm.service.prompt;

import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;

import java.util.List;

/** 提示词场景策略。 */
public interface IPromptStrategy {

    /** 本策略负责的场景，用作工厂查找键 */
    PromptSceneEnumVO scene();

    /** 提示词形状标识，进计划缓存的 key。 */
    default String profile() {
        return "";
    }

    /** 系统段：同一数据集内应逐字稳定。 */
    String system(PromptContextVO context);

    /** 用户段：每问必变。 */
    String user(PromptContextVO context);

    /** 之前轮次的消息，默认取上下文里带过来的那份。 */
    default List<LlmMessageVO> history(PromptContextVO context) {
        return context == null ? List.of() : context.historyOrEmpty();
    }

    /** 追加在用户段之后的消息，默认没有。 */
    default List<LlmMessageVO> extras(PromptContextVO context) {
        return List.of();
    }
}
