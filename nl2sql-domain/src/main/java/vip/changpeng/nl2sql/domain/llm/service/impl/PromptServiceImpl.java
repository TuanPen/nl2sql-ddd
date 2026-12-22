package vip.changpeng.nl2sql.domain.llm.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IPromptStrategy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 提示词组装：按场景分发到策略。 */
@Service
public class PromptServiceImpl implements IPromptService {

    private static final Logger log = LoggerFactory.getLogger(PromptServiceImpl.class);

    private final Map<PromptSceneEnumVO, IPromptStrategy> strategies =
            new EnumMap<>(PromptSceneEnumVO.class);

    public PromptServiceImpl(List<IPromptStrategy> promptStrategies) {
        for (IPromptStrategy strategy : promptStrategies) {
            IPromptStrategy existing = strategies.put(strategy.scene(), strategy);
            if (existing != null) {
                throw new IllegalStateException("提示词场景重复注册: " + strategy.scene().getCode()
                        + " -> " + existing.getClass().getSimpleName()
                        + " / " + strategy.getClass().getSimpleName());
            }
        }
        log.info("提示词场景已注册: {}", strategies.keySet());
    }

    @Override
    public PromptPairVO build(PromptContextVO context) {
        if (context == null || context.getScene() == null) {
            throw new IllegalStateException("提示词上下文缺少场景");
        }
        IPromptStrategy strategy = strategies.get(context.getScene());
        if (strategy == null) {
            throw new IllegalStateException("没有该场景的提示词策略: " + context.getScene().getCode());
        }
        String system = strategy.system(context);
        String user = strategy.user(context);
        if (system == null || system.isBlank()) {
            // 空系统段等于把全部规则丢掉，模型会自由发挥；宁可在这里失败
            throw new IllegalStateException("系统段为空，策略实现有误: "
                    + strategy.getClass().getSimpleName());
        }
        PromptPairVO pair = PromptPairVO.builder()
                .scene(context.getScene())
                .system(system)
                .user(user == null ? "" : user)
                .history(strategy.history(context))
                .extras(strategy.extras(context))
                .build();
        log.debug("prompt 渲染完成 {}", pair.shape());
        return pair;
    }

    @Override
    public boolean supports(PromptSceneEnumVO scene) {
        return scene != null && strategies.containsKey(scene);
    }

    @Override
    public String profile(PromptSceneEnumVO scene) {
        IPromptStrategy strategy = scene == null ? null : strategies.get(scene);
        // 拿不到策略时返回空串而不是抛异常：它只服务于缓存 key，不该让问答失败
        return strategy == null ? "" : strategy.profile();
    }
}
