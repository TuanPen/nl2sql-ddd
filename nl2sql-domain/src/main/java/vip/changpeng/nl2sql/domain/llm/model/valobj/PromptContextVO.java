package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;

import java.time.LocalDate;
import java.util.List;
/** 提示词上下文：一次渲染需要的全部输入。 */
@Getter
@Builder
public class PromptContextVO {

    /** 场景，与策略一一对应 */
    private final PromptSceneEnumVO scene;

    /** 用户原话 */
    private final String question;

    /** 语义层快照：prompt 只放召回范围内的对象，但结构示例要取自真实语义层 */
    private final SemanticModelAggregate model;

    /** 召回结果，决定 prompt 里出现哪些表 / 列 / 指标 */
    private final RecallResultVO recall;

    /** 业务日期，默认今天；进用户轮，绝不进系统段 */
    @Builder.Default
    private final LocalDate today = LocalDate.now();

    /** 本域业务数据的最新日期（dataset.data_to），未知时为 null。 */
    private final LocalDate dataThroughDate;

    /** 自愈用：上一轮的报错或校验问题（人话 + 可执行的修改建议） */
    private final String previousError;

    /** 自愈用：模型上一轮的原始输出，放回 assistant 轮让它对着改 */
    private final String previousOutput;

    /** 澄清用：待用户选择的候选（同义词冲突或范围过宽时给出） */
    private final List<String> candidates;

    /** 结果摘要（作答场景用）：由调用方把结果表压成文本，避免 prompt 层依赖执行器 */
    private final String resultDigest;

    /** 之前轮次的消息，按对话顺序，不含系统段。 */
    private final List<LlmMessageVO> history;

    /** 目标库方言，只有直写 SQL 的场景需要。 */
    private final SqlDialectEnumVO dialect;

    /** 目标数据库产品名（如 MySQL 8.0），只用于提示词里的事实陈述，不参与判定 */
    private final String dbProduct;

    /** 用户在澄清中已经确认的前提（整句，如「问：算金额还是数量？ */
    @Builder.Default
    private final List<String> confirmed = List.of();

    /** 澄清轮次已用完：本轮禁止再输出 clarify。 */
    @Builder.Default
    private final boolean clarifyLastRound = false;

    /** 本次调用有没有"用户"可以回答澄清。 */
    @Builder.Default
    private final boolean userAvailable = true;

    public boolean hasPrevious() {
        return previousError != null && !previousError.isBlank();
    }

    /** 历史轮次，永不为 null；顺序即对话顺序 */
    public List<LlmMessageVO> historyOrEmpty() {
        return history == null ? List.of() : List.copyOf(history);
    }

    public List<String> candidates() {
        return candidates == null ? List.of() : candidates;
    }

    /** 已确认前提，永不为 null；顺序即用户回答顺序 */
    public List<String> confirmedOrEmpty() {
        return confirmed == null ? List.of() : List.copyOf(confirmed);
    }

    public String questionText() {
        return question == null ? "" : question.trim();
    }
}
