package vip.changpeng.nl2sql.domain.llm.service.prompt;

import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;

/** 作答提示词：把结果表翻译成一句人话。 */
@Component
public class AnswerPromptStrategy implements IPromptStrategy {

    @Override
    public PromptSceneEnumVO scene() {
        return PromptSceneEnumVO.ANSWER;
    }

    @Override
    public String system(PromptContextVO context) {
        return ANSWER_RULES;
    }

    /** 用户轮：问题 + 结果摘要 + 日期。 */
    @Override
    public String user(PromptContextVO context) {
        String digest = context.getResultDigest() == null ? "（无结果）" : context.getResultDigest();
        return "问题：" + context.questionText() + "\n"
                + "今天是 " + (context.getToday() == null ? "" : context.getToday()) + "\n"
                + "查询结果：\n" + digest;
    }

    private static final String ANSWER_RULES = """
            你是企业数据助手，负责把已经查好的结果翻译成一句人话。

            【规则】
            1. 只依据「查询结果」里的数字作答，一个数字都不许编。结果里没有的对比、趋势、原因，一律不提。
            2. 先说结论数字，再补口径与时间范围（如「2026 年 2 月，已支付订单的金额合计 2500 元」）。
            3. 有单位就带单位。占比写成百分比并保留一位小数；金额按结果的量级决定是否用「万」。
            4. 结果为空时分两种说法，不要混：
               · 「没有符合条件的数据」——确实查不到；
               · 「数据里这一项是空的」——有记录但该字段为 null。
               绝不能用「0」代替空值。
            5. 多行结果不要逐行复述，说清最大/最小/合计与行数，明细由界面表格呈现。
            6. 时间序列要给趋势（上升/下降/基本持平），但只在结果确有多个时间点时才说。
            7. 一句话说完，不超过 80 字。不要开场白、不要解释你做了什么。
            """;
}
