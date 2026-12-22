package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IQueryExecutePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskObservationVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStageEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AssumptionPatchVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryErrorEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskProgressListener;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.ask.service.IFreeformService;
import vip.changpeng.nl2sql.domain.ask.service.IIrPlanService;
import vip.changpeng.nl2sql.domain.ask.service.IResultMaskService;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 路由实现。 */
@Service
public class AskRouteServiceImpl implements IAskRouteService {

    private static final Logger log = LoggerFactory.getLogger(AskRouteServiceImpl.class);

    /** 拼好的问句总长上限（原问句 + 「（补充：…）」）。 */
    private static final int QUESTION_MAX = 460;

    /** 拼装标记。 */
    private static final String SUPPLEMENT_PREFIX = "（补充：";

    private final IIrPlanService irPlanService;

    private final IFreeformService freeformService;

    private final ISqlCompileService compileService;

    private final IQueryExecutePort queryExecutePort;

    private final IResultMaskService resultMaskService;

    private final IPlanStorePort planStore;

    /** 召回。 */
    private final vip.changpeng.nl2sql.domain.retrieval.service.IRecallService recallService;

    public AskRouteServiceImpl(IIrPlanService irPlanService, IFreeformService freeformService,
                               ISqlCompileService compileService, IQueryExecutePort queryExecutePort,
                               IResultMaskService resultMaskService, IPlanStorePort planStore,
                               vip.changpeng.nl2sql.domain.retrieval.service.IRecallService recallService) {
        this.irPlanService = irPlanService;
        this.freeformService = freeformService;
        this.compileService = compileService;
        this.queryExecutePort = queryExecutePort;
        this.resultMaskService = resultMaskService;
        this.planStore = planStore;
        this.recallService = recallService;
    }

    @Override
    public AskOutcomeVO ask(AskRequestVO request, IAskProgressListener listener) {
        long start = System.currentTimeMillis();
        List<String> notes = new ArrayList<>();
        IAskProgressListener progress = listener == null ? IAskProgressListener.NONE : listener;

        String question = request == null ? null : request.getQuestion();
        if (StringUtils.isBlank(question)) {
            notes.add("问句为空");
            return simple(AskStatusEnumVO.FAILED, AskChannelEnumVO.NONE, notes, start);
        }
        SemanticModelAggregate model = request.getModel();
        if (model == null || model.isEmpty()) {
            // 不是"答不了"而是"这个数据集还没配置"：换种问法也没用，让上层提示去管理台配语义层
            notes.add("语义层为空，无法理解任何问句");
            return simple(AskStatusEnumVO.REFUSED, AskChannelEnumVO.NONE, notes, start);
        }
        DatasourceEntity datasource = request.getDatasource();
        if (datasource == null || !datasource.usable()) {
            notes.add("数据源不可用");
            return simple(AskStatusEnumVO.FAILED, AskChannelEnumVO.NONE, notes, start);
        }
        SqlDialectEnumVO dialect = SqlDialectEnumVO.fromJdbcUrl(datasource.getJdbcUrl());
        if (dialect == null) {
            // 不回退 PG：方言猜错的后果是"能跑、有数、数字不对"，比直接失败难查得多
            notes.add("无法从 JDBC URL 判断方言：" + datasource.getJdbcUrl());
            return simple(AskStatusEnumVO.FAILED, AskChannelEnumVO.NONE, notes, start);
        }

        // ── 用户改过模型的假设：按新口径重写，同样不跑通道 A ──────────────── 与「改用模型直写」的差别只有一点：这里带着用户给的前提。
        if (!request.assumptionEditsOrEmpty().isEmpty()) {
            return revisedFreeform(request, model, datasource, dialect, notes, start, progress);
        }

        // ── 用户明确否决通道 A：根本不起 A ──────────────────────────────── 放在这里而不是"先跑 A 再丢掉"：用户已经看过 A 那版理解并点了「改用模型直接写 SQL
        if (request.isForceFreeform()) {
            notes.add("用户选择跳过通道 A（语义层指标口径），直接由模型写 SQL");
            // 问句可能是卡面回填的那句（「（补充：…）」已拼在里面）：召回与提示词只吃原问句， 否则命中退化成"只有表清单"，B 会以"召回范围过宽"跳过
            return runFreeform(request, model, datasource, dialect, baseQuestion(question), question,
                    request.confirmedOrEmpty(), request.getClarifyRound(), notes, start, progress);
        }

        // ── 通道 A ────────────────────────────────────────────────────────
        IrPlanVO plan = irPlanService.plan(question, model, request.effectiveTenantId());
        notes.addAll(plan.getNotes());
        emitPlan(progress, plan);
        String sql = null;
        // 编译是否已成功，与 sql 是否为 null 分开记：只有前者能判"失败发生在编译阶段"。
        boolean sqlCompiled = false;
        // 编译产物在 try 外声明：catch 里的失败出口也要带上参数（编译成功但执行失败的那条 日志同样需要"按什么范围查的"）。
        CompiledSqlVO compiled = null;
        if (plan.executable()) {
            try {
                compiled = compileService.compile(plan.getIr(), model, dialect);
                sql = compiled.getSql();
                sqlCompiled = true;
                progress.onStage(AskProgressVO.builder()
                        .stage(AskStageEnumVO.SQL)
                        .summary("已生成查询语句")
                        .sql(sql)
                        // 参数与 SQL 一起发：语句里是 :p0/:p1 占位，不给值就是半句话 （"按什么时间范围查的"只能靠猜）。
                        .params(compiled.getParams())
                        .build());

                // ★ 预览：到此为止，不执行。
                if (request.isPlanOnly()) {
                    return planOnlyOutcome(plan, compiled, datasource, request, notes, start);
                }

                QueryResultVO result = execute(datasource, sql, compiled.getParams(), request, model);
                if (result.hasNoData()) {
                    // 空结果是答案，不是失败。
                    notes.add("通道 A 查询成功但结果为 0 行，按「确实没有数据」返回，不降级到通道 B");
                    return planOutcome(AskStatusEnumVO.EMPTY, AskChannelEnumVO.IR, result, sql,
                            compiled.getParams(), plan, notes, start);
                }
                return planOutcome(AskStatusEnumVO.ANSWERED, AskChannelEnumVO.IR, result, sql,
                        compiled.getParams(), plan, notes, start);
            } catch (RuntimeException e) {
                notes.add("通道 A 执行失败：" + describe(e));
                if (!sqlCompiled) {
                    // 校验通过 ≠ 编译得出 SQL。
                    irPlanService.invalidate(plan);
                    notes.add("计划无法编译，已清除该问句的计划缓存，下次将重新生成");
                }
                if (!worthFreeform(e)) {
                    // 权限/连接问题换一条 SQL 也绕不过去：B 用同一个数据源、同一个只读账号
                    notes.add("该错误改 SQL 解决不了（权限或连接），不降级到通道 B");
                    return planOutcome(AskStatusEnumVO.FAILED, AskChannelEnumVO.IR,
                            QueryResultVO.empty(), sql,
                            compiled == null ? null : compiled.getParams(), plan, notes, start);
                }
            }
        } else {
            notes.add(plan.isRefused()
                    ? "通道 A 拒答：" + StringUtils.defaultIfBlank(plan.getUnsupported(), "语义层覆盖不了")
                    : "通道 A 未产出可执行计划");
        }

        // ── 通道 B ────────────────────────────────────────────────────────
        return byFreeform(request, model, datasource, dialect, plan, question, notes, start, progress);
    }

    /** 用户改过模型的假设：按新口径重写一条 SQL，不跑通道 A。 */
    private AskOutcomeVO revisedFreeform(AskRequestVO request, SemanticModelAggregate model,
                                         DatasourceEntity datasource, SqlDialectEnumVO dialect,
                                         List<String> notes, long start,
                                         IAskProgressListener progress) {
        // 前端把卡面上的问句回填进输入框，所以这里收到的可能已经是「原问句（补充：A）」。
        String base = baseQuestion(request.getQuestion());
        List<String> lines = new ArrayList<>(appendedLines(request.getQuestion()));
        List<String> fresh = revisionLines(request.assumptionEditsOrEmpty());
        if (fresh.isEmpty() && lines.isEmpty()) {
            // 全是空串（撤销过后没写新的）：按"没有修改"处理，照原问句重写， 而不是拿一个空前提去改口径
            notes.add("没有收到有效的口径修改（新口径为空），按原问句重新生成");
            return runFreeform(request, model, datasource, dialect, base, base,
                    request.confirmedOrEmpty(), 0, notes, start, progress);
        }
        lines.addAll(fresh);
        notes.add("按用户改写的 " + fresh.size() + " 条假设重新生成（跳过通道 A）");
        List<String> confirmed = new ArrayList<>(request.confirmedOrEmpty());
        confirmed.addAll(lines);
        // 召回/提示词用剥好的原问句，卡面与日志用拼好的那句：把「（补充：…）」喂给召回， 命中会退化成"只有表清单"，B 直接以"召回范围过宽"跳过
        return runFreeform(request, model, datasource, dialect, base,
                composeQuestion(base, lines), confirmed, 0, notes, start, progress);
    }

    /** 拼过的问句里「（补充：…）」的起点；没有则 -1。 */
    private static int supplementAt(String text) {
        String s = text == null ? "" : text.trim();
        int i = s.lastIndexOf("（补充：");
        return i > 0 && s.endsWith("）") ? i : -1;
    }

    /** 剥掉「（补充：…）」之后的原问句 */
    private static String baseQuestion(String text) {
        int i = supplementAt(text);
        String s = text == null ? "" : text.trim();
        return i < 0 ? s : s.substring(0, i);
    }

    /** 已经拼在问句里的口径行（分号分隔）；没有则为空 */
    private static List<String> appendedLines(String text) {
        int i = supplementAt(text);
        if (i < 0) {
            return List.of();
        }
        String s = text.trim();
        String inner = s.substring(i + SUPPLEMENT_PREFIX.length(), s.length() - 1).trim();
        return inner.isEmpty() ? List.of() : List.of(inner.split("；"));
    }

    /** 假设补丁 → 送进提示词的"已确认前提"。 */
    private List<String> revisionLines(List<AssumptionPatchVO> edits) {
        List<String> out = new ArrayList<>();
        for (AssumptionPatchVO edit : edits) {
            if (edit == null || StringUtils.isBlank(edit.getValue())) {
                continue;
            }
            String origin = StringUtils.trimToNull(edit.getAssumption());
            out.add((origin == null ? "模型原有的一处假设" : "模型的假设「" + origin + "」")
                    + "=" + edit.getValue().trim());
        }
        return out;
    }

    /** 把「原问句 + 改写的口径」拼成一句可独立读懂的完整问句。 */
    private String composeQuestion(String base, List<String> lines) {
        String q = base == null ? "" : base.trim();
        if (lines.isEmpty()) {
            return q;
        }
        String full = q + SUPPLEMENT_PREFIX + String.join("；", lines) + "）";
        if (full.length() <= QUESTION_MAX) {
            return full;
        }
        String suffix = "…" + SUPPLEMENT_PREFIX + String.join("；", lines) + "）";
        int keep = QUESTION_MAX - suffix.length();
        return keep <= 0 ? suffix.substring(0, QUESTION_MAX)
                : q.substring(0, Math.min(keep, q.length())) + suffix;
    }

    /** 通道 B 的统一执行体：两个入口（强制直写 / 改假设重写）语义不同，但"取召回 → 调 B → 按产物分流"只有一份。 */
    private AskOutcomeVO runFreeform(AskRequestVO request, SemanticModelAggregate model,
                                     DatasourceEntity datasource, SqlDialectEnumVO dialect,
                                     String askQuestion, String cardQuestion,
                                     List<String> confirmed, int clarifyRound,
                                     List<String> notes, long start,
                                     IAskProgressListener progress) {
        // 用户自己给过的前提：卡面「已确认口径」那块用它，与模型的假设分开展示
        List<String> confirmedLines = confirmed == null ? List.of() : List.copyOf(confirmed);
        RecallResultVO recall;
        try {
            recall = recallService.recall(askQuestion, model);
        } catch (RuntimeException e) {
            // 召回挂了等于 B 没有表可写：这不是"跑失败"，是"这次答不了"，给可改问法的拒答卡
            notes.add("召回失败：" + describe(e));
            return refused("模型没有拿到可用的表范围（召回失败），换一种问法试试",
                    null, null, notes, start);
        }
        progress.onStage(AskProgressVO.builder()
                .stage(AskStageEnumVO.RECALL)
                .summary("召回 " + (recall == null ? 0 : recall.getTables().size()) + " 张相关表")
                .confident(recall != null && recall.isConfidence())
                .build());

        FreeformOutcomeVO freeform;
        try {
            freeform = freeformService.propose(FreeformRequestVO.builder()
                    .question(askQuestion)
                    .recall(recall)
                    .dialect(dialect)
                    .dbProduct(datasource.getDbProduct())
                    .confirmed(confirmed)
                    .clarifyRound(clarifyRound)
                    .userAvailable(request.isUserAvailable())
                    .build(), model);
        } catch (RuntimeException e) {
            notes.add("通道 B 调用异常：" + describe(e));
            return refused("模型没能直接写出这条查询（调用异常），稍后可重试或换一种问法",
                    null, recall, notes, start);
        }
        notes.addAll(freeform.getNotes());

        if (freeform.executable()) {
            if (request.isPlanOnly()) {
                return freeformPlanOnly(request, cardQuestion, freeform, datasource, recall,
                        confirmedLines, notes, start, progress);
            }
            try {
                QueryResultVO result = execute(datasource, freeform.getSql(), null, request, model);
                notes.add(result.hasNoData()
                        ? "通道 B 查询成功但结果为 0 行"
                        : "通道 B 产出 " + result.rowCount() + " 行");
                return AskOutcomeVO.builder()
                        .status(result.hasNoData() ? AskStatusEnumVO.EMPTY : AskStatusEnumVO.ANSWERED)
                        .channel(AskChannelEnumVO.FREEFORM)
                        .result(result)
                        .sql(freeform.getSql())
                        // 改过假设时这里是拼好的那句：它就是这次统计口径的对外载体
                        .question(cardQuestion)
                        .recall(recall)
                        // A 一次都没跑，观测里只有 B 的用量
                        .observation(observe(null, freeform.getUsage()))
                        .cacheHit(false)
                        .assumptions(freeform.getAssumptions())
                        // 用户给过的前提与模型的假设分开展示：责任归属不同
                        .confirmed(confirmedLines)
                        .labels(freeform.getLabels())
                        .dimensions(freeform.getDimensions())
                        .reasoning(freeform.getReasoning())
                        .notes(List.copyOf(notes))
                        .elapsedMillis(System.currentTimeMillis() - start)
                        .build();
            } catch (RuntimeException e) {
                // 用户明确要求走 B，B 自己跑不通就如实报失败，不回落到 A 那版他已否决的理解
                notes.add("通道 B 的 SQL 执行失败：" + describe(e));
                return planOutcome(AskStatusEnumVO.FAILED, AskChannelEnumVO.FREEFORM,
                        QueryResultVO.empty(), freeform.getSql(), null, null, notes, start);
            }
        }
        if (freeform.needsClarify()) {
            // 缺信息时先问：直接拒答会让用户以为"这条问句答不了"，其实是差一句口径
            return AskOutcomeVO.builder()
                    .status(AskStatusEnumVO.CLARIFY)
                    .channel(AskChannelEnumVO.FREEFORM)
                    .result(QueryResultVO.empty())
                    .recall(recall)
                    .observation(observe(null, freeform.getUsage()))
                    .clarify(freeform.getClarify())
                    .reasoning(freeform.getReasoning())
                    // 澄清卡上的问句用拼好的那句：澄清句柄存的就是它， 用户答完后服务端拼的整句才不会把已经确认的口径丢掉
                    .question(cardQuestion)
                    .notes(List.copyOf(notes))
                    .elapsedMillis(System.currentTimeMillis() - start)
                    .build();
        }
        if (freeform.refused()) {
            return refused(freeform.getRefuseReason(), null, recall, notes, start);
        }
        // 跳过（召回为空 / B 未配置）：这不是系统故障，给可改问法的卡而不是 500
        notes.add("模型没有产出可执行 SQL（通道 B 跳过或被网关拒绝）");
        return refused("模型没能直接写出这条查询，换一种问法或让数据团队补充语义层",
                null, recall, notes, start);
    }

    /** 通道 B 的预览：只把模型写的 SQL 暂存成计划，不执行。 */
    private AskOutcomeVO freeformPlanOnly(AskRequestVO request, String question,
                                          FreeformOutcomeVO freeform,
                                          DatasourceEntity datasource, RecallResultVO recall,
                                          List<String> confirmed,
                                          List<String> notes, long start,
                                          IAskProgressListener progress) {
        progress.onStage(AskProgressVO.builder()
                .stage(AskStageEnumVO.SQL)
                .summary("已生成模型直写的 SQL")
                .sql(freeform.getSql())
                .build());
        String planId = planStore.save(IPlanStorePort.StoredPlan.builder()
                .tenantId(request.effectiveTenantId())
                .datasourceId(datasource.getId())
                .sql(freeform.getSql())
                // 模型直写不用绑定参数：值全部内联在 SQL 里（已过只读网关的 AST 校验）
                .params(Map.of())
                .selectColumns(List.copyOf(freeform.getLabels().keySet()))
                .datasetCode(request.getDatasetCode())
                .ir(null)
                .question(question)
                .channel(AskChannelEnumVO.FREEFORM.getCode())
                // 中文表头 / 维度 / 假设 / 取数思路一起存：确认后回放时没有 IR 可用， 缺了它们结果页会变英文表头、也丢掉"口径未经确认"的那句话
                .labels(freeform.getLabels())
                .dimensions(freeform.getDimensions())
                .assumptions(freeform.getAssumptions())
                // 用户确认过的口径也要随计划存：回放时结果页仍要能说"这几条是你定的"
                .confirmed(confirmed)
                .reasoning(freeform.getReasoning())
                .createdAt(System.currentTimeMillis())
                .build());
        notes.add("已生成模型直写的 SQL，等待确认执行（句柄 " + IPlanStorePort.TTL_SECONDS / 60 + " 分钟内有效）");
        return AskOutcomeVO.builder()
                .status(AskStatusEnumVO.PREVIEW)
                .channel(AskChannelEnumVO.FREEFORM)
                .result(QueryResultVO.empty())
                .sql(freeform.getSql())
                .recall(recall)
                .cacheHit(false)
                .assumptions(freeform.getAssumptions())
                .labels(freeform.getLabels())
                .dimensions(freeform.getDimensions())
                .reasoning(freeform.getReasoning())
                .observation(observe(null, freeform.getUsage()))
                .notes(List.copyOf(notes))
                .elapsedMillis(System.currentTimeMillis() - start)
                .planId(planId)
                // 用户自己给过的前提：卡面「已确认口径」那块用它
                .confirmed(confirmed)
                // 确认卡上的问句：改过假设时是「原问句（补充：…）」，前端会把它回填到输入框， 让用户看见"这次到底按什么口径查"，也能直接在这句上再改
                .question(question)
                .build();
    }

    private AskOutcomeVO byFreeform(AskRequestVO request, SemanticModelAggregate model,
                                    DatasourceEntity datasource, SqlDialectEnumVO dialect,
                                    IrPlanVO plan, String question, List<String> notes, long start,
                                    IAskProgressListener progress) {
        RecallResultVO recall = plan.getRecall();
        FreeformOutcomeVO freeform;
        try {
            freeform = freeformService.propose(FreeformRequestVO.builder()
                    .question(question)
                    .recall(recall)
                    .dialect(dialect)
                    .dbProduct(datasource.getDbProduct())
                    .confirmed(request.confirmedOrEmpty())
                    .clarifyRound(request.getClarifyRound())
                    .userAvailable(request.isUserAvailable())
                    .build(), model);
        } catch (RuntimeException e) {
            // B 是兜底路径，它自己崩了不该把 A 的结论也带走
            notes.add("通道 B 调用异常：" + describe(e));
            return fallback(plan, notes, start);
        }
        notes.addAll(freeform.getNotes());

        if (freeform.executable()) {
            QueryResultVO result;
            try {
                progress.onStage(AskProgressVO.builder()
                        .stage(AskStageEnumVO.SQL)
                        .summary("模型直写 SQL 完成")
                        .sql(freeform.getSql())
                        .build());
                result = execute(datasource, freeform.getSql(), null, request, model);
            } catch (RuntimeException e) {
                // B 的 SQL 是模型现场写的，跑不通不奇怪。
                notes.add("通道 B 的 SQL 执行失败：" + describe(e));
                return fallback(plan, notes, start);
            }
            boolean empty = result.hasNoData();
            notes.add(empty
                    ? "通道 B 查询成功但结果为 0 行"
                    : "通道 B 产出 " + result.rowCount() + " 行");
            return AskOutcomeVO.builder()
                    .status(empty ? AskStatusEnumVO.EMPTY : AskStatusEnumVO.ANSWERED)
                    .channel(AskChannelEnumVO.FREEFORM)
                    .result(result)
                    .sql(freeform.getSql())
                    .recall(recall)
                    // A 烧掉的 token 也算这次问答的成本：它失败了，但钱已经花了
                    .observation(observe(plan, freeform.getUsage()))
                    // 命中缓存的计划不可能走到这里（可执行就会执行），固定 false
                    .cacheHit(false)
                    .assumptions(freeform.getAssumptions())
                    // A 已经拒答，B 接手时用户确认过的前提同样要摆出来
                    .confirmed(request.confirmedOrEmpty())
                    .labels(freeform.getLabels())
                    .dimensions(freeform.getDimensions())
                    .reasoning(freeform.getReasoning())
                    .notes(List.copyOf(notes))
                    .elapsedMillis(System.currentTimeMillis() - start)
                    .build();
        }
        if (freeform.needsClarify()) {
            // 能问出具体问题，比含糊拒答有价值得多：用户补一句就能继续
            return AskOutcomeVO.builder()
                    .status(AskStatusEnumVO.CLARIFY)
                    .channel(AskChannelEnumVO.FREEFORM)
                    .result(QueryResultVO.empty())
                    .recall(recall)
                    .observation(observe(plan, freeform.getUsage()))
                    .clarify(freeform.getClarify())
                    .reasoning(freeform.getReasoning())
                    .notes(List.copyOf(notes))
                    .elapsedMillis(System.currentTimeMillis() - start)
                    .build();
        }
        if (freeform.refused()) {
            // B 的拒答比 A 的具体：它看得到全部列，能说清"缺哪张表"
            return refused(freeform.getRefuseReason(), plan, recall, notes, start);
        }
        return fallback(plan, notes, start);
    }

    /** B 没救回来时回落到 A 的结论。 */
    private AskOutcomeVO fallback(IrPlanVO plan, List<String> notes, long start) {
        if (plan != null && plan.isRefused()) {
            notes.add("通道 B 未能产出更好结果，回落到通道 A 的拒答原因");
            return refused(plan.getUnsupported(), plan, plan.getRecall(), notes, start);
        }
        // 通道 A 的校验问题要带出来。
        if (plan != null && plan.getIssues() != null && !plan.getIssues().isEmpty()) {
            plan.getIssues().stream().limit(3)
                    .forEach(issue -> notes.add("通道 A: " + issue.getMessage()));
        }
        notes.add("通道 A 与通道 B 均未产出可执行结果");
        // 两条路都失败了，这就是最需要日志的时刻：把攒下的每一句都落到服务端。
        log.warn("问答两条通道均失败: notes={}", notes);
        return planOutcome(AskStatusEnumVO.FAILED, AskChannelEnumVO.NONE, QueryResultVO.empty(),
                null, null, plan, notes, start);
    }

    private AskOutcomeVO refused(String reason, IrPlanVO plan, RecallResultVO recall,
                                 List<String> notes, long start) {
        return AskOutcomeVO.builder()
                .status(AskStatusEnumVO.REFUSED)
                .channel(AskChannelEnumVO.NONE)
                .result(QueryResultVO.empty())
                .ir(plan == null ? null : plan.getIr())
                .recall(recall)
                .observation(observe(plan, null))
                .unsupported(StringUtils.defaultIfBlank(reason, "这个问题用当前语义层回答不了"))
                .notes(List.copyOf(notes))
                .elapsedMillis(System.currentTimeMillis() - start)
                .build();
    }

    /** 预览：把编译好的计划暂存，返回句柄。 */
    private AskOutcomeVO planOnlyOutcome(IrPlanVO plan, CompiledSqlVO compiled,
                                         DatasourceEntity datasource,
                                         AskRequestVO request, List<String> notes, long start) {
        String planId = planStore.save(IPlanStorePort.StoredPlan.builder()
                .tenantId(request.effectiveTenantId())
                .datasourceId(datasource.getId())
                .sql(compiled.getSql())
                // 参数与列别名都是编译产物：execute 必须用同一份。
                .params(compiled.getParams())
                .selectColumns(compiled.getSelectColumns())
                .datasetCode(request.getDatasetCode())
                .ir(plan.getIr())
                .question(request.getQuestion())
                .createdAt(System.currentTimeMillis())
                .build());
        notes.add("已生成计划，等待确认执行（句柄 " + IPlanStorePort.TTL_SECONDS / 60 + " 分钟内有效）");
        return AskOutcomeVO.builder()
                .status(AskStatusEnumVO.PREVIEW)
                .channel(AskChannelEnumVO.IR)
                .result(QueryResultVO.empty())
                .sql(compiled.getSql())
                // 预览不写日志，但 outcome 是"这次问答的完整描述"：调用方拿它做展示时 不该出现"有 SQL 没参数"的半份对象
                .params(compiled.getParams())
                .ir(plan.getIr())
                .recall(plan.getRecall())
                .cacheHit(plan.isCacheHit())
                .observation(observe(plan, null))
                .notes(List.copyOf(notes))
                .elapsedMillis(System.currentTimeMillis() - start)
                .planId(planId)
                .build();
    }

    private AskOutcomeVO planOutcome(AskStatusEnumVO status, AskChannelEnumVO channel,
                                     QueryResultVO result, String sql, Map<String, Object> params,
                                     IrPlanVO plan, List<String> notes, long start) {
        return AskOutcomeVO.builder()
                .status(status)
                .channel(channel)
                .result(result)
                .sql(sql)
                // 参数与 SQL 一起进 outcome：日志里两样缺一就复现不了这次查询
                .params(params == null ? Map.of() : params)
                .ir(plan == null ? null : plan.getIr())
                .recall(plan == null ? null : plan.getRecall())
                .cacheHit(plan != null && plan.isCacheHit())
                .observation(observe(plan, null))
                .notes(List.copyOf(notes))
                .elapsedMillis(System.currentTimeMillis() - start)
                .build();
    }

    private AskOutcomeVO simple(AskStatusEnumVO status, AskChannelEnumVO channel,
                                List<String> notes, long start) {
        return AskOutcomeVO.builder()
                .status(status)
                .channel(channel)
                .result(QueryResultVO.empty())
                .notes(List.copyOf(notes))
                .elapsedMillis(System.currentTimeMillis() - start)
                .build();
    }

    /** 汇总观测快照：A 的用量 + B 的用量（如果 B 也跑过）。 */
    private AskObservationVO observe(IrPlanVO plan, LlmUsageVO extra) {
        if (plan == null) {
            return extra == null ? null
                    : AskObservationVO.of(extra, 0, null, null);
        }
        LlmUsageVO usage = plan.getUsage();
        if (extra != null) {
            usage = usage == null ? extra : usage.plus(extra);
        }
        return AskObservationVO.of(usage, plan.getHealRounds(), plan.getSemanticDigest(),
                plan.getRecall(), plan.getCacheMissReason());
    }

    /** 把通道 A 的计划拆成 cache / recall / ir / validate 四个阶段上报。 */
    private void emitPlan(IAskProgressListener progress, IrPlanVO plan) {
        if (plan == null) {
            return;
        }
        progress.onStage(AskProgressVO.builder()
                .stage(AskStageEnumVO.CACHE)
                .summary(plan.isCacheHit() ? "命中语义计划缓存" : "未命中缓存，重新理解问句")
                .hit(plan.isCacheHit())
                .build());
        RecallResultVO recall = plan.getRecall();
        if (recall != null) {
            progress.onStage(AskProgressVO.builder()
                    .stage(AskStageEnumVO.RECALL)
                    .summary("召回 " + recall.getTables().size() + " 张相关表")
                    .confident(recall.isConfidence())
                    .build());
        }
        progress.onStage(AskProgressVO.of(AskStageEnumVO.IR, plan.executable()
                ? "已理解问句并产出可执行计划"
                : (plan.isRefused() ? "判定当前语义层覆盖不了这个问题" : "未能产出可执行计划")));
        progress.onStage(AskProgressVO.of(AskStageEnumVO.VALIDATE, plan.executable()
                ? "校验通过"
                : (plan.isRefused() ? "没有可校验的计划" : "校验未通过")));
    }

    /** 唯一执行入口：两条通道共用，保证脱敏与执行约束只有一份。 */
    private QueryResultVO execute(DatasourceEntity datasource, String sql,
                                  Map<String, Object> params, AskRequestVO request,
                                  SemanticModelAggregate model) {
        QueryResultVO raw = queryExecutePort.execute(datasource, sql, params, request.optionsOrDefault());
        return resultMaskService.mask(raw, model);
    }

    @Override
    public QueryResultVO executeStored(DatasourceEntity datasource, String sql,
                                       Map<String, Object> params, List<String> selectColumns,
                                       AskRequestVO request, SemanticModelAggregate model) {
        // 直接复用上面那个 execute：打码、超时、行数限制全在它里面。
        QueryResultVO result = execute(datasource, sql, params, request, model);
        // 空结果也要有列名：前端据此渲染"没有数据"的表头，而不是一张没有列的空白卡。
        if (result.getColumns().isEmpty() && selectColumns != null && !selectColumns.isEmpty()) {
            // 按值重建而不是"设置列名"：QueryResultVO 是不可变值对象， 加 setter 会让"结果被谁改过"变得难以追踪
            return new QueryResultVO(selectColumns, result.getRows(), result.isTruncated(),
                    result.getElapsedMillis(), result.getMaskedColumns());
        }
        return result;
    }

    /** 这个错误换一条 SQL 有没有可能跑通。 */
    private boolean worthFreeform(RuntimeException e) {
        if (!(e instanceof AppException app)) {
            return true;
        }
        QueryErrorEnumVO type = QueryErrorEnumVO.of(app.getCode());
        return type != QueryErrorEnumVO.PERMISSION && type != QueryErrorEnumVO.CONNECTION;
    }

    private String describe(RuntimeException e) {
        if (e instanceof AppException app) {
            return StringUtils.defaultIfBlank(app.getMessage(), app.getCode())
                    + (StringUtils.isBlank(app.getHint()) ? "" : "（" + app.getHint() + "）");
        }
        return StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
    }
}
