package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.CacheMissReasonEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.SelfHealResultVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.service.IIrPlanService;
import vip.changpeng.nl2sql.domain.ask.service.IIrSelfHealService;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IDatasetDataRangePort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.types.common.TenantConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 通道 A 的计划生成：缓存 → 召回 → 提示词 → 模型 → 解析 → 校验 → 自愈。 */
@Service
public class IrPlanServiceImpl implements IIrPlanService {

    private static final Logger log = LoggerFactory.getLogger(IrPlanServiceImpl.class);

    private final IMetaRepository metaRepository;

    private final IPlanCachePort planCache;

    private final IRecallService recallService;

    private final IPromptService promptService;

    private final ILlmPort llmPort;

    private final IIrParsePort irParsePort;

    private final IIrValidateService validateService;

    private final IIrSelfHealService healService;

    /** 数据时间范围：让 prompt 知道"这个库真的到哪天"，而不是只看系统当天 */
    private final IDatasetDataRangePort dataRangePort;

    public IrPlanServiceImpl(IMetaRepository metaRepository,
                             IPlanCachePort planCache,
                             IRecallService recallService,
                             IPromptService promptService,
                             ILlmPort llmPort,
                             IIrParsePort irParsePort,
                             IIrValidateService validateService,
                             IIrSelfHealService healService,
                             IDatasetDataRangePort dataRangePort) {
        this.metaRepository = metaRepository;
        this.planCache = planCache;
        this.recallService = recallService;
        this.promptService = promptService;
        this.llmPort = llmPort;
        this.irParsePort = irParsePort;
        this.validateService = validateService;
        this.healService = healService;
        this.dataRangePort = dataRangePort;
    }

    @Override
    public IrPlanVO plan(String question, SemanticModelAggregate model, Long tenantId) {
        List<String> notes = new ArrayList<>();
        if (model == null || model.isEmpty()) {
            notes.add("语义层为空，无法生成计划");
            return IrPlanVO.builder().notes(notes).build();
        }
        if (StringUtils.isBlank(question)) {
            notes.add("问句为空");
            return IrPlanVO.builder().notes(notes).build();
        }
        long tenant = tenantId == null ? TenantConstants.PLATFORM_TENANT_ID : tenantId;
        PlanCacheKeyVO key = buildKey(question, model, tenant, notes);

        CacheLookup lookup = lookupCache(key, model, question, notes);
        if (lookup.hasPlan()) {
            return lookup.getPlan();
        }
        return generate(question, model, key, notes, lookup.getMiss());
    }

    // 缓存

    /** 建 key。 */
    private PlanCacheKeyVO buildKey(String question, SemanticModelAggregate model, long tenant,
                                    List<String> notes) {
        String digest;
        try {
            digest = metaRepository.semanticDigest(model.getDatasetCode(), tenant);
        } catch (RuntimeException e) {
            log.warn("语义层指纹读取失败，本次跳过计划缓存: {}", e.getMessage());
            notes.add("语义层指纹读取失败，本次不使用计划缓存");
            return null;
        }
        return new PlanCacheKeyVO(model.getDatasetCode(), tenant, question, llmPort.mode(),
                promptService.profile(PromptSceneEnumVO.ASK_IR), digest);
    }

    /** 查缓存并复验，未命中时顺带归因。 */
    private CacheLookup lookupCache(PlanCacheKeyVO key, SemanticModelAggregate model,
                                    String question, List<String> notes) {
        if (key == null) {
            return CacheLookup.miss(CacheMissReasonEnumVO.SKIP_NO_DIGEST);
        }
        Optional<QueryIRVO> cached;
        try {
            cached = planCache.find(key);
        } catch (RuntimeException e) {
            // 缓存是旁路，读失败不能影响问答
            log.warn("读取计划缓存失败，按未命中处理: {}", e.getMessage());
            notes.add("计划缓存读取失败，已跳过");
            return CacheLookup.miss(CacheMissReasonEnumVO.READ_FAILED);
        }
        if (cached.isEmpty()) {
            return CacheLookup.miss(explainMiss(key));
        }

        IrValidateResultVO rechecked = validateService.validate(cached.get(), model, question);
        if (rechecked.executable()) {
            notes.add("命中计划缓存，跳过模型调用");
            log.debug("计划缓存命中: {}", key.describe());
            return CacheLookup.hit(IrPlanVO.builder()
                    .ir(rechecked.getIr())
                    .cacheHit(true)
                    .cacheKey(key.cacheKey())
                    .cacheKeyVO(key)
                    // 命中缓存 = 没有模型调用：token 全 0，但档位要留着， 否则这条日志在"按档位统计"里会变成一个不存在的档位
                    .usage(LlmUsageVO.none(llmPort.mode(), null))
                    .semanticDigest(key.getSemanticDigest())
                    .notes(notes)
                    .build());
        }

        // 复验失败：留着它只会让这条问句每次都先失败一次再重来
        String reason = rechecked.blockingSummary();
        log.info("计划缓存复验失败，淘汰后重新生成: {} 原因={}", key.describe(), reason);
        evictQuietly(key);
        notes.add("缓存中的计划已失效（" + reason + "），已清除并重新生成");
        return CacheLookup.miss(CacheMissReasonEnumVO.REVALIDATE_FAILED);
    }

    /** 把"没查到 key"归因成具体原因：从没缓存过 / 语义层变了 / 格式升了 / 换了档位。 */
    private CacheMissReasonEnumVO explainMiss(PlanCacheKeyVO key) {
        List<PlanCacheHistoryVO> history;
        try {
            history = planCache.history(key);
        } catch (RuntimeException e) {
            log.warn("读取缓存历史失败，本次按 NO_ENTRY 归因: {}", e.getMessage());
            history = List.of();
        }
        return CacheMissReasonEnumVO.diagnose(key.getModelTier(), key.getPlanFormat(), history);
    }

    /** 一次缓存查询的结论：要么命中（带计划），要么未命中（带原因）。 */
    private static final class CacheLookup {

        private final IrPlanVO plan;

        private final CacheMissReasonEnumVO miss;

        private CacheLookup(IrPlanVO plan, CacheMissReasonEnumVO miss) {
            this.plan = plan;
            this.miss = miss;
        }

        static CacheLookup hit(IrPlanVO plan) {
            return new CacheLookup(plan, null);
        }

        static CacheLookup miss(CacheMissReasonEnumVO miss) {
            return new CacheLookup(null, miss);
        }

        boolean hasPlan() {
            return plan != null;
        }

        IrPlanVO getPlan() {
            return plan;
        }

        CacheMissReasonEnumVO getMiss() {
            return miss;
        }
    }

    /** 下游编译失败时回调：把这条刚刚写进去（或刚被命中）的计划清掉。 */
    @Override
    public void invalidate(IrPlanVO plan) {
        PlanCacheKeyVO key = plan == null ? null : plan.getCacheKeyVO();
        if (key == null) {
            return;
        }
        log.info("计划编译失败，淘汰缓存避免同一问句反复命中: {}", key.describe());
        evictQuietly(key);
    }

    private void evictQuietly(PlanCacheKeyVO key) {
        try {
            planCache.evict(key);
        } catch (RuntimeException e) {
            // 淘汰失败不影响本次问答，只是这条脏数据下次还会被复验一次
            log.warn("淘汰计划缓存失败: {}", e.getMessage());
        }
    }

    // 生成

    /** 取本域数据最新日；未知返回 null（prompt 那一行整个不下发） */
    private java.time.LocalDate dataThroughOf(SemanticModelAggregate model) {
        if (model == null) {
            return null;
        }
        try {
            IDatasetDataRangePort.Range range = dataRangePort.cached(model.getDatasetCode());
            return range != null && range.known() ? range.getTo() : null;
        } catch (RuntimeException e) {
            // 读范围失败不该影响出计划：没有它只是少一条提示
            log.debug("读取数据截止日失败: {}", e.getMessage());
            return null;
        }
    }

    private IrPlanVO generate(String question, SemanticModelAggregate model, PlanCacheKeyVO key,
                              List<String> notes, CacheMissReasonEnumVO miss) {
        RecallResultVO recall = recallService.recall(question, model);

        PromptPairVO pair = promptService.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.ASK_IR)
                .question(question)
                .model(model)
                .recall(recall)
                // 数据截止日：历史库/演示库靠它把相对时间换到真实有数据的周期。
                .dataThroughDate(dataThroughOf(model))
                .build());
        // 临时诊断开关：NL2SQL_DUMP_PROMPT=1 时把两段 prompt 打到日志， 用来确认"规则说剔掉的列到底有没有出现在清单里"。
        if ("1".equals(System.getenv("NL2SQL_DUMP_PROMPT"))) {
            log.info("=== PROMPT SYSTEM ===\n{}", pair.getSystem());
            log.info("=== PROMPT USER ===\n{}", pair.getUser());
        }
        LlmResponseVO response = llmPort.complete(LlmRequestVO.json(pair.messages()));
        LlmUsageVO usage = LlmUsageVO.of(llmPort.mode(), response);
        if (response.isTruncated()) {
            // 截断的输出必然解析失败，重试同样会截断
            notes.add("模型输出被长度限制截断，无法得到完整计划");
            return failed(recall, key, notes, List.of(), 0, usage, miss);
        }

        IrParseResultVO parsed = irParsePort.parse(response.getContent());
        if (parsed.refused()) {
            notes.add("模型拒答：" + parsed.getUnsupported());
            return IrPlanVO.builder()
                    .recall(recall).refused(true).unsupported(parsed.getUnsupported())
                    .cacheKey(key == null ? null : key.cacheKey())
                    .usage(usage)
                    .semanticDigest(digestOf(key))
                    .cacheMissReason(miss)
                    .notes(notes)
                    .build();
        }
        if (parsed.failed()) {
            notes.add("模型输出无法解析：" + parsed.getError());
            return failed(recall, key, notes,
                    List.of(IrIssueVO.error("output", parsed.getError(), "只输出一个 JSON 对象")),
                    0, usage, miss);
        }

        IrValidateResultVO validated = validateService.validate(parsed.getIr(), model, question);
        int healRounds = 0;
        if (validated.hasBlockingIssue() && llmPort.realModel()) {
            SelfHealResultVO afterHeal = healService.heal(question, recall, model,
                    pair.messages(), response.getContent(), validated.getIssues());
            healRounds = afterHeal.getRounds();
            // 自愈每轮都是完整表结构的重新推理，是整条链路里最贵的一笔。
            usage = usage.plus(afterHeal.getUsage());
            validated = afterHeal.validatedOr(validated);
            // 日志要取自愈自己的那份：它把"为什么没修（没有提示词策略/桩档）" 也写在了 logs 里，而 validatedOr 回落时会用首轮的日志盖掉它
            notes.addAll(afterHeal.getValidated() == null
                    ? List.of() : afterHeal.getValidated().getLogs());
        } else {
            notes.addAll(validated.getLogs());
        }

        if (!validated.executable()) {
            notes.add("校验未通过：" + validated.blockingSummary());
            return failed(recall, key, notes, validated.getIssues(), healRounds, usage, miss);
        }

        cacheQuietly(key, validated.getIr(), recall, notes, question, model);
        return IrPlanVO.builder()
                .ir(validated.getIr())
                .recall(recall)
                .cacheKey(key == null ? null : key.cacheKey())
                .cacheKeyVO(key)
                .healRounds(healRounds)
                .usage(usage)
                .semanticDigest(digestOf(key))
                .cacheMissReason(miss)
                .issues(validated.getIssues())
                .notes(notes)
                .build();
    }

    /** 指标与问句的词面匹配检查。 */
    private boolean metricNamedInQuestion(QueryIRVO ir, SemanticModelAggregate model,
                                         String question) {
        if (ir == null || model == null || ir.getMetrics() == null || ir.getMetrics().isEmpty()) {
            return true;   // 列表型查询（不要统计）不涉及指标，照常缓存
        }
        String q = question == null ? "" : question.replace(" ", "");
        java.util.Map<String, MetaMetricEntity> byCode = new java.util.HashMap<>();
        if (model.getMetrics() != null) {
            for (MetaMetricEntity m : model.getMetrics()) {
                byCode.put(m.getCode(), m);
            }
        }
        for (MetricRefVO ref : ir.getMetrics()) {
            MetaMetricEntity m = byCode.get(ref.getCode());
            if (m == null) {
                continue;   // 定义找不到就交给别的环节，不在这里判
            }
            boolean hit = false;
            if (m.getBizName() != null && q.contains(m.getBizName().replace(" ", ""))) {
                hit = true;
            }
            if (!hit && m.getAliases() != null) {
                for (String alias : m.getAliases()) {
                    if (alias != null && !alias.isBlank() && q.contains(alias.replace(" ", ""))) {
                        hit = true;
                        break;
                    }
                }
            }
            if (!hit) {
                log.info("指标 {}（{}）的名称与别名都未出现在问句「{}」里，疑似就近借用，本次不写缓存",
                        m.getCode(), m.getBizName(), question);
                return false;
            }
        }
        return true;
    }

    /** 按三条规则决定写不写，写失败只记日志。 */
    private void cacheQuietly(PlanCacheKeyVO key, QueryIRVO ir, RecallResultVO recall,
                              List<String> notes, String question, SemanticModelAggregate model) {
        if (key == null) {
            return;
        }
        if (!metricNamedInQuestion(ir, model, question)) {
            notes.add("指标名与问句对不上，本次不写缓存（避免一个借错的计划被永久回放）");
            return;
        }
        if (!llmPort.realModel()) {
            notes.add("当前档位 " + llmPort.mode() + " 不是真实模型，计划不写缓存");
            return;
        }
        if (!recall.isConfidence()) {
            notes.add("召回置信度不足，计划不写缓存（缓存一个猜测会让错误对所有人生效）");
            return;
        }
        try {
            planCache.save(key, ir);
            notes.add("计划已写入缓存");
        } catch (RuntimeException e) {
            log.warn("写入计划缓存失败，不影响本次问答: {}", e.getMessage());
            notes.add("计划写入缓存失败，本次回答不受影响");
        }
    }

    private IrPlanVO failed(RecallResultVO recall, PlanCacheKeyVO key, List<String> notes,
                            List<IrIssueVO> issues, int healRounds, LlmUsageVO usage,
                            CacheMissReasonEnumVO miss) {
        return IrPlanVO.builder()
                .recall(recall)
                .cacheKey(key == null ? null : key.cacheKey())
                .issues(issues == null ? List.of() : issues)
                .healRounds(healRounds)
                .usage(usage)
                .semanticDigest(digestOf(key))
                .cacheMissReason(miss)
                .notes(notes)
                .build();
    }

    /** 缓存键里已经算好了语义指纹，这里只是取出来；没有键说明本次没参与缓存 */
    private String digestOf(PlanCacheKeyVO key) {
        return key == null ? null : key.getSemanticDigest();
    }
}
