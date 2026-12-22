package vip.changpeng.nl2sql.domain.llm.service.prompt;

import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;

import java.time.format.DateTimeFormatter;
import java.util.List;

/** 自愈提示词：把上一轮的校验问题回灌，要求只改错的地方。 */
@Component
public class HealPromptStrategy implements IPromptStrategy {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final IrPromptStrategy base;

    public HealPromptStrategy(IrPromptStrategy base) {
        this.base = base;
    }

    @Override
    public PromptSceneEnumVO scene() {
        return PromptSceneEnumVO.HEAL;
    }

    @Override
    public String system(PromptContextVO context) {
        return base.system(context);
    }

    @Override
    public String user(PromptContextVO context) {
        StringBuilder sb = new StringBuilder();
        if (context.historyOrEmpty().isEmpty()) {
            // 退化路径：调用方没给历史（首轮输出缺失），本轮用户段必须自包含， 否则模型不知道在答什么问题
            String today = context.getToday() == null
                    ? java.time.LocalDate.now().format(DATE) : context.getToday().format(DATE);
            sb.append("问题：").append(context.questionText()).append("\n")
                    .append("今天是 ").append(today).append("，相对时间请换算成具体日期。\n\n");
        }
        return sb.append("【你上一次的输出被判为不可执行】\n")
                .append(context.getPreviousError() == null ? "（未提供具体原因）" : context.getPreviousError())
                .append("\n\n请只修改导致上述问题的部分，其余字段逐字保持不变，重新输出完整的 JSON 对象。\n")
                .append("如果问题确实是语义层覆盖不了（缺少指标或列），直接输出 {\"unsupported\":\"具体原因\"}。")
                .toString();
    }

    /** 模型上一轮的原始输出放在哪。 */
    @Override
    public List<LlmMessageVO> extras(PromptContextVO context) {
        if (!context.historyOrEmpty().isEmpty()) {
            return List.of();
        }
        String previous = context.getPreviousOutput();
        if (previous == null || previous.isBlank()) {
            return List.of();
        }
        return List.of(LlmMessageVO.assistant(previous));
    }
}
