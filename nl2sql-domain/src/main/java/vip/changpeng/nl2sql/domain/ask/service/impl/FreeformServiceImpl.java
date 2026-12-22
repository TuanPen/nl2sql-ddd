package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IFreeformParsePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformParseResultVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformPolicyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformSqlVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.service.IFreeformService;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlGuardPolicyVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlGuardService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.List;

/** 通道 B 的编排：提示词 → 模型 → 解析 → 安全网关 →（被拒则回灌重试）。 */
@Service
public class FreeformServiceImpl implements IFreeformService {

    private static final Logger log = LoggerFactory.getLogger(FreeformServiceImpl.class);

    private static final String PARSE_HINT = "输出不是合法 JSON，或三种形状一个都没给。必须是 "
            + "{\"sql\":\"SELECT ...\",\"assumptions\":[]}、"
            + "{\"clarify\":[{\"id\":\"q1\",\"question\":\"...\",\"options\":[\"...\"]}]}、"
            + "{\"refuse\":\"...\"} 三者之一";

    private final ILlmPort llmPort;

    private final IPromptService promptService;

    private final IFreeformParsePort parsePort;

    private final ISqlGuardService guardService;

    private final FreeformPolicyVO policy;

    public FreeformServiceImpl(ILlmPort llmPort, IPromptService promptService,
                               IFreeformParsePort parsePort, ISqlGuardService guardService,
                               FreeformPolicyVO policy) {
        this.llmPort = llmPort;
        this.promptService = promptService;
        this.parsePort = parsePort;
        this.guardService = guardService;
        this.policy = policy == null ? FreeformPolicyVO.defaults() : policy;
    }

    @Override
    public boolean available() {
        return policy.isEnabled() && llmPort.realModel();
    }

    @Override
    public FreeformOutcomeVO propose(FreeformRequestVO request, SemanticModelAggregate model) {
        List<String> notes = new ArrayList<>();
        if (!available()) {
            notes.add("通道 B 未启用（需要真实模型且开关打开）");
            return FreeformOutcomeVO.skipped(notes);
        }
        if (request == null || StringUtils.isBlank(request.getQuestion())) {
            notes.add("问句为空，不走通道 B");
            return FreeformOutcomeVO.skipped(notes);
        }
        if (model == null || model.isEmpty()) {
            notes.add("语义层为空，不走通道 B");
            return FreeformOutcomeVO.skipped(notes);
        }
        RecallResultVO recall = request.getRecall();
        if (recall == null || recall.emptyResult()) {
            notes.add("召回为空，没有可写的表");
            return FreeformOutcomeVO.skipped(notes);
        }
        if (recall.isScopeTooWide()) {
            // 只给了表清单、没有列：让模型写 SQL 必然是猜列名
            notes.add("召回范围过宽（没有字段清单），不走通道 B");
            return FreeformOutcomeVO.skipped(notes);
        }
        int columns = countColumns(recall, model);
        if (columns == 0) {
            notes.add("召回的表没有任何可下发列，不走通道 B");
            return FreeformOutcomeVO.skipped(notes);
        }
        if (columns > policy.effectiveMaxColumns()) {
            notes.add("候选列数 " + columns + " 超过上限 " + policy.effectiveMaxColumns() + "，不走通道 B");
            return FreeformOutcomeVO.skipped(notes);
        }
        if (!promptService.supports(PromptSceneEnumVO.FREEFORM_SQL)) {
            // 装配漏了策略时明确失败，不要静默退回 A：调用方会以为"B 没有更好的答案"
            notes.add("缺少直写 SQL 的提示词策略");
            return FreeformOutcomeVO.skipped(notes);
        }
        return generate(request, model, recall, notes);
    }

    private FreeformOutcomeVO generate(FreeformRequestVO request, SemanticModelAggregate model,
                                       RecallResultVO recall, List<String> notes) {
        boolean noClarify = isNoClarify(request);
        PromptPairVO pair = promptService.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.FREEFORM_SQL)
                .question(request.getQuestion())
                .model(model)
                .recall(recall)
                .dialect(request.getDialect())
                .dbProduct(request.getDbProduct())
                .confirmed(request.confirmedOrEmpty())
                .clarifyLastRound(noClarify && request.isUserAvailable())
                .userAvailable(request.isUserAvailable())
                .build());

        int rounds = policy.effectiveMaxRounds();
        // 每轮都累加：B 的重试与澄清续接是分开的多次调用，只看最后一次会把成本算成 1/3
        LlmUsageVO usage = LlmUsageVO.none(llmPort.mode(), null);
        String feedback = null;
        for (int round = 1; round <= rounds; round++) {
            String user = feedback == null ? pair.getUser() : pair.getUser() + "\n\n" + feedback;
            LlmResponseVO response;
            try {
                response = llmPort.complete(LlmRequestVO.json(List.of(
                        LlmMessageVO.system(pair.getSystem()),
                        LlmMessageVO.user(user))));
            } catch (RuntimeException e) {
                // 模型侧失败不该把整次问答变成 500：退回 A 的结论，比抛出去更好
                log.warn("通道 B 第 {} 轮模型调用失败: {}", round, e.getMessage());
                notes.add("通道 B 模型调用失败，已放弃");
                return FreeformOutcomeVO.builder()
                        .status(FreeformStatusEnumVO.SKIPPED)
                        .rounds(round)
                        .usage(usage)
                        .notes(notes)
                        .build();
            }
            usage = usage.plus(LlmUsageVO.of(llmPort.mode(), response));
            if (response.isTruncated()) {
                // 截断的输出必然解析失败，再重试同样会截断
                notes.add("通道 B 第 " + round + " 轮输出被长度限制截断");
                break;
            }

            FreeformParseResultVO parsed = parsePort.parse(response.getContent());
            if (parsed.failed()) {
                notes.add("通道 B 第 " + round + " 轮输出无法解析：" + parsed.errorText());
                feedback = "【上一次的输出无法解析】\n" + parsed.errorText() + "\n" + PARSE_HINT;
                continue;
            }

            FreeformSqlVO value = parsed.getValue();
            if (value.refused()) {
                // 拒答是正常结论，不重试：再问一轮它还是拒答，只是多花一次调用
                notes.add("通道 B 模型拒答：" + value.getRefuse());
                return base(FreeformStatusEnumVO.REFUSE, request, notes, round, usage)
                        .refuseReason(value.getRefuse())
                        .reasoning(value.getReasoning())
                        .build();
            }
            if (value.needsClarify()) {
                if (noClarify) {
                    // 不允许澄清却在问：当成"格式不对"再给一次机会，而不是返回一张没有答案的卡
                    notes.add("通道 B 第 " + round + " 轮仍要求澄清，但本轮不允许");
                    feedback = noClarifyFeedback(request);
                    continue;
                }
                List<FreeformClarifyVO> questions = value.getClarify().stream()
                        .filter(FreeformClarifyVO::valid)
                        .limit(policy.effectiveMaxClarifyQuestions())
                        .toList();
                notes.add("通道 B 第 " + round + " 轮要求澄清：" + questions.size() + " 个问题");
                return base(FreeformStatusEnumVO.CLARIFY, request, notes, round, usage)
                        .clarifyRound(request.getClarifyRound() + 1)
                        .clarify(questions)
                        .reasoning(value.getReasoning())
                        .build();
            }
            if (!value.executable()) {
                notes.add("通道 B 第 " + round + " 轮既没有 SQL 也没有澄清或拒答");
                feedback = "【上一次的输出没有给出任何可用内容】\n" + PARSE_HINT;
                continue;
            }

            try {
                String sql = guardService.checkFreeform(value.getSql(), model,
                        request.getDialect(), SqlGuardPolicyVO.defaults());
                notes.add("通道 B 第 " + round + " 轮产出 SQL（" + sql.length() + " 字符）");
                log.info("通道 B 产出 SQL: round={} {}", round, value.shape());
                return base(FreeformStatusEnumVO.SQL, request, notes, round, usage)
                        .sql(sql)
                        .reasoning(value.getReasoning())
                        .assumptions(value.getAssumptions())
                        .labels(value.getLabels())
                        .dimensions(value.getDimensions())
                        .build();
            } catch (AppException e) {
                // 网关的原话包含"哪一列/哪个函数不允许"，这正是模型下一轮要改的地方
                String hint = StringUtils.isBlank(e.getHint()) ? "" : "\n" + e.getHint();
                notes.add("通道 B 第 " + round + " 轮被安全网关拒绝：" + e.getMessage());
                feedback = "【上一次的 SQL 被安全网关拒绝】\n" + e.getMessage() + hint
                        + "\n请按同样的 JSON 结构修正后重新输出。";
            }
        }

        notes.add("通道 B 用完 " + rounds + " 轮仍未产出可执行 SQL");
        return FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.FAILED)
                .clarifyRound(request.getClarifyRound())
                .rounds(rounds)
                .usage(usage)
                .notes(notes)
                .build();
    }

    /** 本轮是否禁止澄清：没人可问、轮次用完、或配置把澄清关掉 */
    private boolean isNoClarify(FreeformRequestVO request) {
        if (!request.isUserAvailable()) {
            return true;
        }
        return policy.effectiveMaxClarifyRounds() <= 0
                || request.getClarifyRound() >= policy.effectiveMaxClarifyRounds();
    }

    /** 两种"不许澄清"的来由不同，回灌的话也必须不同。 */
    private String noClarifyFeedback(FreeformRequestVO request) {
        if (!request.isUserAvailable()) {
            return "本轮没有用户可问：禁止输出 clarify。请在 sql 与 refuse 之间选一个；"
                    + "能算就按最接近的常用口径出 sql，并把你替他决定的每一项写进 assumptions。";
        }
        return "澄清轮次已用完，本轮禁止输出 clarify：请在 sql 与 refuse 之间选一个。";
    }

    private FreeformOutcomeVO.FreeformOutcomeVOBuilder base(FreeformStatusEnumVO status,
                                                            FreeformRequestVO request,
                                                            List<String> notes, int rounds,
                                                            LlmUsageVO usage) {
        return FreeformOutcomeVO.builder()
                .status(status)
                .clarifyRound(request.getClarifyRound())
                .rounds(rounds)
                .usage(usage)
                .notes(notes);
    }

    /** 可下发的列数；与提示词用的是同一个判据，避免"服务层放行、提示词里却没有" */
    private int countColumns(RecallResultVO recall, SemanticModelAggregate model) {
        int count = 0;
        for (String name : recall.getTables()) {
            MetaTableEntity table = model.findTable(name).orElse(null);
            if (table == null || table.getColumns() == null) {
                continue;
            }
            for (MetaColumnEntity column : table.getColumns()) {
                if (column.isFreeformVisible(table)) {
                    count++;
                }
            }
        }
        return count;
    }
}
