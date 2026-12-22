package vip.changpeng.nl2sql.domain.llm.service;

import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;

/** 提示词组装。 */
public interface IPromptService {

    /** 渲染。 */
    PromptPairVO build(PromptContextVO context);

    /** 该场景是否有策略，供上层在发起调用前判断，避免走到一半才发现不支持 */
    boolean supports(PromptSceneEnumVO scene);

    /** 该场景的提示词形状标识，进计划缓存的 key。 */
    String profile(PromptSceneEnumVO scene);
}
