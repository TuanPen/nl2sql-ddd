package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.SelfHealResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IIrSelfHealService;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRoleEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.types.common.SqlgenConstants;

import java.util.ArrayList;
import java.util.List;

/** 自愈实现：轮次骨架固定，修复手段交给模型（模板方法 + 外部策略）。 */
@Service
public class IrSelfHealServiceImpl implements IIrSelfHealService {

    private static final Logger log = LoggerFactory.getLogger(IrSelfHealServiceImpl.class);

    private final ILlmPort llmPort;

    private final IPromptService promptService;

    private final IIrParsePort irParsePort;

    private final vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService validateService;

    public IrSelfHealServiceImpl(ILlmPort llmPort, IPromptService promptService,
                                 IIrParsePort irParsePort,
                                 vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService validateService) {
        this.llmPort = llmPort;
        this.promptService = promptService;
        this.irParsePort = irParsePort;
        this.validateService = validateService;
    }

    @Override
    public SelfHealResultVO heal(String question, RecallResultVO recall, SemanticModelAggregate model,
                                 List<LlmMessageVO> firstMessages, String rawOutput,
                                 List<IrIssueVO> issues) {
        List<String> logs = new ArrayList<>();
        List<IrIssueVO> blocking = blockingOf(issues);
        // 用量与轮次随结果返回：它们在下面每一轮里累加，退出路径有五个， 逐个手写很容易漏掉一条（漏掉的那条统计上就是"没花 token 的自愈"）
        LlmUsageVO usage = LlmUsageVO.none(llmPort.mode(), null);
        int rounds = 0;
        if (!llmPort.realModel()) {
            logs.add("未接入真实模型，跳过错因修复");
            return noHeal(new IrValidateResultVO(null, logs, blocking), usage, rounds);
        }
        if (blocking.isEmpty()) {
            return noHeal(new IrValidateResultVO(null, logs, List.of()), usage, rounds);
        }
        if (!promptService.supports(PromptSceneEnumVO.HEAL)) {
            logs.add("没有自愈提示词策略，跳过修复");
            return noHeal(new IrValidateResultVO(null, logs, blocking), usage, rounds);
        }

        // 已经发生的对话：首轮一问一答，之后每轮追加"哪里错了 + 模型的回答"。
        List<LlmMessageVO> conversation = openConversation(firstMessages, rawOutput);
        String previousError = summarize(blocking);
        String previousOutput = rawOutput;
        List<IrIssueVO> current = blocking;

        for (int round = 1; round <= SqlgenConstants.HEAL_MAX_ROUNDS; round++) {
            PromptPairVO pair = promptService.build(PromptContextVO.builder()
                    .scene(PromptSceneEnumVO.HEAL)
                    .question(question)
                    .model(model)
                    .recall(recall)
                    .previousError(previousError)
                    .previousOutput(previousOutput)
                    .history(conversation)
                    .build());
            LlmResponseVO response = llmPort.complete(LlmRequestVO.json(pair.messages()));
            rounds++;
            usage = usage.plus(LlmUsageVO.of(llmPort.mode(), response));
            if (response.isTruncated()) {
                // 截断的输出必然解析失败，再重试同样会截断；如实记录并停止
                logs.add("自愈第 " + round + " 轮输出被长度限制截断，停止修复");
                break;
            }

            IrParseResultVO parsed = irParsePort.parse(response.getContent());
            if (parsed.refused()) {
                logs.add("自愈第 " + round + " 轮模型改为拒答：" + parsed.getUnsupported());
                return attempted(new IrValidateResultVO(null, logs, blocking), usage, rounds);
            }

            // 这一轮无论成败都进历史：下一轮模型必须看到自己上一版写了什么， 否则它会重新推理一遍，经常在新的地方出错
            conversation.add(LlmMessageVO.user(pair.getUser()));
            conversation.add(LlmMessageVO.assistant(response.getContent()));

            if (parsed.failed()) {
                // 解析失败也要回灌，否则下一轮模型不知道自己上一版就不是合法 JSON
                logs.add("自愈第 " + round + " 轮输出无法解析：" + parsed.getError());
                previousError = "上一轮输出不是合法 JSON：" + parsed.getError();
                previousOutput = response.getContent();
                current = List.of(IrIssueVO.error("output", parsed.getError(), "只输出一个 JSON 对象"));
                continue;
            }

            IrValidateResultVO validated = validateService.validate(parsed.getIr(), model, question);
            logs.add("自愈第 " + round + " 轮校验：阻断问题 " + validated.blockingCount() + " 个");
            if (validated.executable()) {
                logs.add("自愈成功（第 " + round + " 轮）");
                log.info("IR 自愈成功: question={} rounds={}", question, round);
                List<String> merged = new ArrayList<>(logs);
                merged.addAll(validated.getLogs());
                return attempted(new IrValidateResultVO(validated.getIr(), merged, validated.getIssues()),
                        usage, rounds);
            }

            current = blockingOf(validated.getIssues());
            previousError = summarize(current);
            previousOutput = response.getContent();
        }

        logs.add("自愈 " + SqlgenConstants.HEAL_MAX_ROUNDS + " 轮后仍不可执行");
        return attempted(new IrValidateResultVO(null, logs, current), usage, rounds);
    }

    /** 没有尝试自愈（非真实档 / 无阻断问题 / 没有自愈提示词）。 */
    private SelfHealResultVO noHeal(IrValidateResultVO validated, LlmUsageVO usage, int rounds) {
        return SelfHealResultVO.builder().validated(validated).usage(usage).rounds(rounds).build();
    }

    /** 真的调过模型（无论成败）：轮次必须 > 0，否则统计上等于没试过 */
    private SelfHealResultVO attempted(IrValidateResultVO validated, LlmUsageVO usage, int rounds) {
        return SelfHealResultVO.builder().validated(validated).usage(usage).rounds(rounds).build();
    }

    /** 用首轮问答开一段对话。 */
    private List<LlmMessageVO> openConversation(List<LlmMessageVO> firstMessages, String firstOutput) {
        List<LlmMessageVO> conversation = new ArrayList<>();
        String firstUser = firstUserOf(firstMessages);
        if (firstUser == null || firstOutput == null || firstOutput.isBlank()) {
            return conversation;
        }
        conversation.add(LlmMessageVO.user(firstUser));
        conversation.add(LlmMessageVO.assistant(firstOutput));
        return conversation;
    }

    private String firstUserOf(List<LlmMessageVO> messages) {
        if (messages == null) {
            return null;
        }
        for (LlmMessageVO message : messages) {
            if (LlmRoleEnumVO.USER == message.getRole()
                    && message.getContent() != null && !message.getContent().isBlank()) {
                return message.getContent();
            }
        }
        return null;
    }

    private List<IrIssueVO> blockingOf(List<IrIssueVO> issues) {
        if (issues == null) {
            return List.of();
        }
        return issues.stream().filter(IrIssueVO::blocking).toList();
    }

    /** 把问题清单压成一句话清单：带位置与修改建议，模型才改得动。 */
    private String summarize(List<IrIssueVO> issues) {
        StringBuilder sb = new StringBuilder();
        for (IrIssueVO issue : issues) {
            sb.append("- [").append(issue.getLocation() == null ? "-" : issue.getLocation())
                    .append("] ").append(issue.getMessage());
            if (issue.getHint() != null && !issue.getHint().isBlank()) {
                sb.append("（建议：").append(issue.getHint()).append('）');
            }
            sb.append('\n');
        }
        return sb.toString().trim();
    }
}
