package vip.changpeng.nl2sql.cases.ask.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.ask.AskDebugDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.api.dto.ask.ClarifyItemDTO;
import vip.changpeng.nl2sql.api.dto.ask.VizHintDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskObservationVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStageEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAnswerComposer;
import vip.changpeng.nl2sql.domain.ask.service.IAskProgressListener;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogOutcomeEnumVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;
import vip.changpeng.nl2sql.domain.monitor.service.IQueryLogService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

import java.util.List;

/** 问答用例：把「数据集编码 + 问句」变成「结果表 + 一句话答案」。 */
@Service
public class AskCaseImpl implements IAskCase {

    private static final Logger log = LoggerFactory.getLogger(AskCaseImpl.class);

    private final IDatasetRepository datasetRepository;

    private final IDatasourceRepository datasourceRepository;

    private final IMetaRepository metaRepository;

    private final IAskRouteService askRouteService;

    private final IAnswerComposer answerComposer;

    private final IQueryLogService queryLogService;

    private final IPlanStorePort planStore;

    /** 澄清 / 下钻句柄；只在需要交互时签发，普通问答不写 Redis */
    private final vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort askHandlePort;

    public AskCaseImpl(IDatasetRepository datasetRepository,
                       IDatasourceRepository datasourceRepository,
                       IMetaRepository metaRepository,
                       IAskRouteService askRouteService,
                       IAnswerComposer answerComposer,
                       IQueryLogService queryLogService, IPlanStorePort planStore,
                       vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort askHandlePort) {
        this.datasetRepository = datasetRepository;
        this.datasourceRepository = datasourceRepository;
        this.metaRepository = metaRepository;
        this.askRouteService = askRouteService;
        this.answerComposer = answerComposer;
        this.queryLogService = queryLogService;
        this.planStore = planStore;
        this.askHandlePort = askHandlePort;
    }

    @Override
    public AskResultDTO executePlan(String planId, AskRequestDTO request, IAskProgressListener listener) {
        // ① 取计划。
        Long actor = request == null ? null : request.getActorTenantId();
        var stored = planStore.load(planId, actor);
        if (stored.isEmpty()) {
            return AskResultDTO.fail(AskErrorStageEnumVO.INPUT.toFailure(
                    "计划已过期或不存在，请重新提问生成确认卡"));
        }
        IPlanStorePort.StoredPlan plan = stored.get();

        // ② 数据源按 id 重新取实体：不用暂存时的快照， 否则中途被停用/改了连接串仍会按旧配置连过去
        DatasourceEntity datasource = datasourceRepository.findById(plan.getDatasourceId());
        if (datasource == null || !datasource.usable()) {
            return AskResultDTO.fail(AskErrorStageEnumVO.CONFIG
                    .toFailure("这条计划绑定的数据源已不可用，请让管理员检查数据源配置"));
        }

        // ③ 语义层重取：打码规则与列标签从这里来，且它可能已被更新—— 用最新的一份是对的（脱敏收紧必须立即生效），而 SQL 仍用确认过的那一版 datasetCode 为空时不查库：load(null。
        SemanticModelAggregate model = plan.getDatasetCode() == null
                ? null
                : metaRepository.load(plan.getDatasetCode(), plan.getTenantId());

        AskRequestVO routeRequest = AskRequestVO.builder()
                .question(plan.getQuestion())
                .model(model)
                .datasource(datasource)
                .tenantId(plan.getTenantId())
                .build();

        long start = System.currentTimeMillis();
        QueryResultVO result;
        // ★ 补发 sql 阶段：回放路径原来一帧进度都不发，前端「执行过程」面板 拿不到 trace.sql 数组。
        if (listener != null) {
            listener.onStage(vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO.builder()
                    .stage(AskStageEnumVO.SQL)
                    .summary("按确认的计划执行")
                    .sql(plan.getSql())
                    // 参数从计划里回放：SQL 是 :p0/:p1 形式，不带值就答不出"按什么范围查的"。
                    .params(plan.getParams())
                    .build());
        }
        try {
            result = askRouteService.executeStored(datasource, plan.getSql(), plan.getParams(),
                    plan.getSelectColumns(), routeRequest, model);
        } catch (RuntimeException e) {
            log.warn("按计划执行失败: planId={} err={}", planId, e.getMessage());
            return AskResultDTO.fail(AskErrorStageEnumVO.EXEC
                    .toFailure("执行这条计划时出错，请重新提问"));
        }

        // ④ 状态：空结果也是答案（与 /api/ask 同一口径，不降级到通道 B—— 用户确认的就是这条 SQL。
        if (listener != null) {
            listener.onStage(vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO.builder()
                    .stage(AskStageEnumVO.SQL)
                    .summary("执行完成")
                    .rowCount(result.rowCount())
                    .truncated(result.isTruncated())
                    .build());
        }
        AskStatusEnumVO status = result.hasNoData() ? AskStatusEnumVO.EMPTY : AskStatusEnumVO.ANSWERED;
        AskOutcomeVO outcome = AskOutcomeVO.builder()
                .status(status)
                // ★ 通道从计划里还原，不能一律写 IR：模型直写出来的那条 SQL 回放时 如果标成"语义层指标"，结果卡会告诉用户这个数字套用了人工确认过的口径。
                .channel(AskChannelEnumVO.ofCode(plan.getChannel()))
                .result(result)
                .sql(plan.getSql())
                // 参数从暂存计划里回放：日志里只有 :p0/:p1 的话，复现时还得回头猜范围
                .params(plan.getParams() == null ? java.util.Map.of() : plan.getParams())
                // ★ 必须把 IR 带上：y 作答层靠它产出中文表头，图表选型也靠它。
                .ir(plan.getIr())
                // 通道 B 的计划没有 IR：中文表头、维度、假设、取数思路都存在计划里， 少了它们结果页会变英文表头，并丢掉"口径未经语义层确认"这句提示
                .labels(plan.getLabels() == null ? java.util.Map.of() : plan.getLabels())
                .dimensions(plan.getDimensions() == null ? List.of() : plan.getDimensions())
                .assumptions(plan.getAssumptions() == null ? List.of() : plan.getAssumptions())
                .confirmed(plan.getConfirmed() == null ? List.of() : plan.getConfirmed())
                .reasoning(plan.getReasoning())
                .notes(List.of("按确认的计划执行（计划生成于 "
                        + ((System.currentTimeMillis() - plan.getCreatedAt()) / 1000) + " 秒前）"))
                .elapsedMillis(System.currentTimeMillis() - start)
                .build();

        AnswerVO answer = answerComposer.compose(AnswerRequestVO.builder()
                .question(plan.getQuestion())
                .model(model)
                .outcome(outcome)
                .build());

        AskResponseDTO data = toResponse(plan.getQuestion(), plan.getDatasetCode(), plan.getTenantId(),
                outcome, answer, false);
        // 执行才记日志：预览不记（见 ask 的说明），执行记——这是一次真实的查询
        data.setQueryLogId(recordLog(plan.getDatasetCode(), plan.getTenantId(), plan.getQuestion(),
                outcome, false, null, null, request.getSessionId()));
        data.setDebug(toDebug(outcome));
        return AskResultDTO.ok(data);
    }

    @Override
    public AskResultDTO ask(AskRequestDTO request, IAskProgressListener listener) {
        // ① 入参
        if (request == null || StringUtils.isBlank(request.getDatasetCode())) {
            return AskResultDTO.fail(AskErrorStageEnumVO.INPUT.toFailure("请在 datasetCode 里指明要问哪个数据集"));
        }
        String question = StringUtils.trimToNull(request.getQuestion());
        if (question == null) {
            return AskResultDTO.fail(AskErrorStageEnumVO.INPUT.toFailure("请把问题写在 question 里"));
        }

        // ② 数据集：不存在与已停用分开说，用户要做的动作不同（换编码 / 找管理员启用）
        String datasetCode = request.getDatasetCode().trim();
        DatasetEntity dataset = datasetRepository.findByCode(datasetCode);
        if (dataset == null) {
            return AskResultDTO.fail(AskErrorStageEnumVO.DATASET.toFailure("没有编码为 " + datasetCode + " 的数据集"));
        }
        if (!dataset.usable()) {
            return AskResultDTO.fail(AskErrorStageEnumVO.DATASET
                    .toFailure("数据集 " + datasetCode + " 已停用，请联系管理员启用"));
        }
        // ②' 归属：这个数据集是不是你的。
        String denied = denyIfForeign(datasetCode, dataset, request);
        if (denied != null) {
            return AskResultDTO.fail(AskErrorStageEnumVO.DATASET.toFailure(denied));
        }

        // ③ 数据源：数据集只是绑定关系，真正能不能连要看数据源
        DatasourceEntity datasource = datasourceRepository.findById(dataset.getDatasourceId());
        if (datasource == null || !datasource.usable()) {
            return AskResultDTO.fail(AskErrorStageEnumVO.CONFIG
                    .toFailure("数据集 " + datasetCode + " 绑定的数据源不可用，请检查数据源配置与启用状态"));
        }

        // ④ 租户：显式传入优先，否则取数据源归属。
        Long tenantId = request.getTenantId() != null ? request.getTenantId() : datasource.getTenantId();

        SemanticModelAggregate model = metaRepository.load(datasetCode, tenantId);
        if (model == null || model.isEmpty()) {
            // 不是异常：新数据集就是这个样子（表还没内省、指标还没配）。
            log.info("数据集 {} 的语义层为空，tenantId={}", datasetCode, tenantId);
        }

        // ⑤ 编排：唯一入口，A/B 判据与执行、脱敏都在里面
        long start = System.currentTimeMillis();
        AskOutcomeVO outcome = askRouteService.ask(AskRequestVO.builder()
                .question(question)
                // 显式传数据集编码：model 可能为空（新数据集），而暂存计划要用它
                .datasetCode(datasetCode)
                .model(model)
                .datasource(datasource)
                .tenantId(tenantId)
                .confirmed(request.getConfirmed() == null ? List.of() : request.getConfirmed())
                .clarifyRound(request.clarifyRoundOrZero())
                .userAvailable(request.canAskUser())
                // 预览开关：编排在编译出 SQL 后停下，把计划暂存成 planId
                .planOnly(request.isPlanOnly())
                // 用户在确认卡上点了「改用模型直接写 SQL」：跳过通道 A，只让 B 出计划
                .forceFreeform(request.isForceFreeform())
                // 用户改了模型的假设：带着新口径重写，同样跳过通道 A
                .assumptionEdits(toAssumptionEdits(request.assumptionEditsOrEmpty()))
                // 调用方身份与"要查哪个租户"分开传：超管可查别的租户， 而计划暂存的归属要记到真实调用方头上
                .actorTenantId(request.getActorTenantId())
                .build(), listener);

        // ⑤' 这次实际按什么口径问的。
        String asked = StringUtils.defaultIfBlank(outcome.getQuestion(), question);

        // ⑥ 没跑成：错误体，不带答案。
        if (outcome.failed()) {
            recordLog(datasetCode, tenantId, asked, outcome, false,
                    request.getAppId(), request.getUserRef(), request.getSessionId());
            return AskResultDTO.fail(AskErrorStageEnumVO.EXEC.toFailure(lastNote(outcome.getNotes())));
        }

        AnswerVO answer = answerComposer.compose(AnswerRequestVO.builder()
                .question(asked)
                .model(model)
                .outcome(outcome)
                .build());

        // ⑥' 预览：不记 query_log。
        if (outcome.getStatus() == AskStatusEnumVO.PREVIEW) {
            AskResponseDTO previewData = toResponse(asked, datasetCode, tenantId,
                    outcome, answer, false);
            previewData.setDebug(toDebug(outcome));
            return AskResultDTO.ok(previewData);
        }

        // 澄清与否只在这里判一次：toResponse 用它决定卡片形态，recordLog 用它决定落库的 outcome。
        boolean clarifying = answer.isClarifying();
        AskResponseDTO data = toResponse(asked, datasetCode, tenantId,
                outcome, answer, clarifying);
        data.setQueryLogId(recordLog(datasetCode, tenantId, asked, outcome, clarifying,
                request.getAppId(), request.getUserRef(), request.getSessionId()));
        data.setDebug(toDebug(outcome));
        return AskResultDTO.ok(data);
    }

    /** 接口层的假设补丁 → 领域值对象。 */
    private List<vip.changpeng.nl2sql.domain.ask.model.valobj.AssumptionPatchVO> toAssumptionEdits(
            List<vip.changpeng.nl2sql.api.dto.ask.AssumptionPatchDTO> edits) {
        if (edits == null || edits.isEmpty()) {
            return List.of();
        }
        return edits.stream()
                .filter(java.util.Objects::nonNull)
                .map(e -> vip.changpeng.nl2sql.domain.ask.model.valobj.AssumptionPatchVO.builder()
                        .assumption(e.getAssumption())
                        .value(e.getValue())
                        .build())
                .toList();
    }

    /** 记一条问句日志并返回 id。 */
    /** 判归属。 */
    private String denyIfForeign(String datasetCode, DatasetEntity dataset, AskRequestDTO request) {
        Long owner = dataset.getTenantId();
        if (owner == null) {
            // 归属不明说明这条记录本身不完整。
            log.warn("数据集 {} 没有归属租户，拒绝问答", datasetCode);
            return "数据集不存在或已停用：" + datasetCode;
        }
        if (request.isActorSuperAdmin()) {
            return null;
        }
        Long actor = request.getActorTenantId();
        if (actor == null) {
            log.warn("问答请求没有调用方身份，拒绝: dataset={}", datasetCode);
            return "数据集不存在或已停用：" + datasetCode;
        }
        if (!actor.equals(owner)) {
            log.warn("越权问答: dataset={} owner={} actor={}", datasetCode, owner, actor);
            return "数据集不存在或已停用：" + datasetCode;
        }
        return null;
    }

    private Long recordLog(String datasetCode, Long tenantId, String question,
                           AskOutcomeVO outcome, boolean clarifying,
                           Long appId, String userRef, String sessionId) {
        AskObservationVO observation = outcome.getObservation();
        QueryResultVO result = outcome.getResult() == null ? QueryResultVO.empty() : outcome.getResult();
        // rounds 的语义是「自愈轮次 + 1」，1 = 首轮就成；通道 B 的行恒为 1， 因为自愈只作用于通道 A 的 IR（B 自己的重试不算自愈）
        int rounds = observation == null ? 1 : observation.getHealRounds() + 1;
        return queryLogService.record(QueryLogVO.builder()
                .datasetCode(datasetCode)
                .tenantId(tenantId)
                // 开放来源由请求对象带进来（@JsonIgnore，HTTP 不可指定）。
                .appId(appId)
                .userRef(userRef)
                .sessionId(sessionId)
                .question(question)
                .outcome(logOutcome(outcome, clarifying))
                .stage(logStage(outcome, clarifying))
                .error(logError(outcome))
                .metric(outcome.getIr() == null ? null : outcome.getIr().getMetric())
                .sqlText(outcome.getSql())
                // 与 sql_text 配套：只存语句的话，日志里那句 order_date >= :p0 永远答不出"按什么范围查的"，而日志的用途正是复现一次查询
                .sqlParams(outcome.getParams())
                .modelVersion(observation == null ? null : observation.getSemanticDigest())
                .rounds(rounds)
                .rowCount(result.rowCount())
                .elapsedMillis(outcome.getElapsedMillis())
                .cacheHit(outcome.isCacheHit())
                .cacheMissReason(observation == null || observation.getCacheMissReason() == null
                        ? null : observation.getCacheMissReason().getCode())
                .channel(outcome.getChannel().getCode())
                .modelMode(observation == null ? null : observation.getModelMode())
                .promptTokens(observation == null ? 0 : observation.getPromptTokens())
                .completionTokens(observation == null ? 0 : observation.getCompletionTokens())
                .cachedTokens(observation == null ? 0 : observation.getCachedTokens())
                .confidence(observation == null ? null : observation.getConfidence())
                .build());
    }

    /** 接口层的状态 → 日志表的结局词表。 */
    private QueryLogOutcomeEnumVO logOutcome(AskOutcomeVO outcome, boolean clarifying) {
        if (clarifying) {
            return QueryLogOutcomeEnumVO.CLARIFY;
        }
        return switch (outcome.getStatus()) {
            case ANSWERED -> QueryLogOutcomeEnumVO.OK;
            case EMPTY -> QueryLogOutcomeEnumVO.EMPTY;
            case CLARIFY -> QueryLogOutcomeEnumVO.CLARIFY;
            case REFUSED -> QueryLogOutcomeEnumVO.REFUSED;
            case FAILED -> QueryLogOutcomeEnumVO.FAILED;
            // 预览在调到这里之前就已经返回（见 ask 的第 ⑥' 步）。
            case PREVIEW -> QueryLogOutcomeEnumVO.CLARIFY;
        };
    }

    /** 失败阶段。 */
    private String logStage(AskOutcomeVO outcome, boolean clarifying) {
        if (clarifying) {
            return null;
        }
        return switch (outcome.getStatus()) {
            case REFUSED -> "UNSUPPORTED";
            case FAILED -> "EXEC";
            default -> null;
        };
    }

    /** 失败原因：拒答用拒答理由，失败用最后一条过程说明（它是结论） */
    private String logError(AskOutcomeVO outcome) {
        if (outcome.refused()) {
            return outcome.getUnsupported();
        }
        if (outcome.failed()) {
            return lastNote(outcome.getNotes());
        }
        return null;
    }

    /** 观测字段 → 接口契约。 */
    private AskDebugDTO toDebug(AskOutcomeVO outcome) {
        AskObservationVO observation = outcome.getObservation();
        if (observation == null) {
            return null;
        }
        return AskDebugDTO.builder()
                .modelMode(observation.getModelMode())
                .origin(observation.originCode())
                .vectorMode(observation.getVectorMode())
                .confidence(observation.getConfidence())
                .promptTokens(observation.getPromptTokens())
                .completionTokens(observation.getCompletionTokens())
                .cachedTokens(observation.getCachedTokens())
                .cachedRatio(observation.cachedRatio())
                .healRounds(observation.getHealRounds())
                .semanticDigest(observation.getSemanticDigest())
                .build();
    }

    /** 领域产物 → 接口契约。 */
    private AskResponseDTO toResponse(String question, String datasetCode, Long tenantId,
                                      AskOutcomeVO outcome, AnswerVO answer, boolean clarifying) {
        QueryResultVO result = outcome.getResult() == null ? QueryResultVO.empty() : outcome.getResult();
        // 作答层给的是中文表头；它为空（如纯文本拒答）时退回 SQL 的原始列名， 空结果也需要列名：前端据此渲染"没有数据"的表头，而不是一张没有任何列的空白卡
        List<String> columns = answer.getColumns().isEmpty() ? result.getColumns() : answer.getColumns();

        // ── 交互句柄：只在真的有交互出口时签发，普通问答不写 Redis ──
        String clarifyId = null;
        List<String> drillable = List.of();
        String drillToken = null;
        if (clarifying) {
            List<ClarifyItemDTO> items = toClarify(answer.getClarify());
            clarifyId = askHandlePort.saveClarify(
                    vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort.ClarifySession.builder()
                            .tenantId(tenantId)
                            .datasetCode(datasetCode)
                            .question(question)
                            .round(0)
                            .questions(items.stream().map(ClarifyItemDTO::getQuestion).toList())
                            .answers(List.of())
                            .build());
        } else {
            vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO ir = outcome.getIr();
            // 预览还没执行过，拒答没有 IR：这两种都不该给下钻入口
            if (ir != null && outcome.getStatus() != AskStatusEnumVO.PREVIEW
                    && outcome.getStatus() != AskStatusEnumVO.REFUSED) {
                java.util.Map<String, String> labels = answer.getLabels() == null
                        ? java.util.Map.of() : answer.getLabels();
                java.util.List<String> raw = ir.drillableColumns();
                java.util.Set<String> names = new java.util.LinkedHashSet<>(raw);
                // 前端表格用的可能是中文表头（labels 把原始列名映射成中文）， 只下发原始列名会让下钻按钮永远不渲染
                for (String alias : raw) {
                    String cn = labels.get(alias);
                    if (cn != null && !cn.isBlank()) {
                        names.add(cn);
                    }
                }
                drillable = new java.util.ArrayList<>(names);
                if (!drillable.isEmpty()) {
                    drillToken = askHandlePort.saveDrill(
                            vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort.DrillSession.builder()
                                    .tenantId(tenantId)
                                    .datasetCode(datasetCode)
                                    .question(question)
                                    .ir(ir)
                                    .labels(labels)
                                    .build());
                }
            }
        }

        // ── 图表选型：哪几列是数值、该画成什么 ── 两个都要给：只给 metricCols 时前端知道"哪几列是数"，但不知道"时序该画折线" （只能一律画柱状，时序图两条腿会挤成一团）。
        List<String> metricCols = List.of();
        VizHintDTO vizHint = null;
        vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO irForChart =
                clarifying ? null : outcome.getIr();
        java.util.Map<String, String> labelMap = answer.getLabels() == null
                ? java.util.Map.of() : answer.getLabels();
        if (irForChart != null) {
            metricCols = irForChart.metricOutputNames().stream()
                    .map(raw -> {
                        String cn = labelMap.get(raw);
                        return cn == null || cn.isBlank() ? raw : cn;
                    })
                    .toList();
            // 选型用原始列名判断：dt_/bk_ 前缀是编译器加的，中文表头上没有
            vizHint = buildVizHint(irForChart, result.getColumns(), irForChart.metricOutputNames());
        } else {
            // ── 兜底：走「确认并查询」时没有 IR ── executePlan 只回放已编译的 SQL，不重新规划，所以 outcome 里没有 IR。
            List<String> selectCols = nonEmpty(result.getColumns())
                    ? result.getColumns() : answer.getColumns();
            List<String> rawMetricCols = rawMetricNames(selectCols, labelMap);
            // 通道 B 的计划里带着模型声明的维度（labels 里维度与指标都有一份，光看 labels 分不开）。
            List<String> declaredDims = outcome.getDimensions() == null ? List.of() : outcome.getDimensions();
            if (!declaredDims.isEmpty()) {
                rawMetricCols = rawMetricCols.stream()
                        .filter(c -> declaredDims.stream().noneMatch(d -> d.equalsIgnoreCase(c)))
                        .toList();
            }
            if (!rawMetricCols.isEmpty()) {
                metricCols = rawMetricCols.stream()
                        .map(raw -> {
                            String cn = labelMap.get(raw);
                            return cn == null || cn.isBlank() ? raw : cn;
                        })
                        .toList();
                vizHint = buildVizHint(null, selectCols, rawMetricCols);
            }
        }

        return AskResponseDTO.builder()
                .question(question)
                .status(clarifying ? AskStatusEnumVO.CLARIFY.getCode() : outcome.getStatus().getCode())
                .statusText(clarifying ? AskStatusEnumVO.CLARIFY.getInfo() : outcome.getStatus().getInfo())
                .channel(outcome.getChannel().getCode())
                .answer(answer.getText())
                .columns(columns)
                .labels(answer.getLabels())
                .rows(clarifying ? List.of() : result.getRows())
                .rowCount(clarifying ? 0 : result.rowCount())
                .metricCols(metricCols)
                .vizHint(vizHint)
                // 时间范围文案：相对时间（"上个月"）只有服务端知道解析成了哪两天。
                .timeRangeText(timeTextOf(outcome.getIr()))
                .truncated(!clarifying && result.isTruncated())
                .maskedColumns(result.getMaskedColumns())
                .sql(clarifying ? null : outcome.getSql())
                .assumptions(outcome.getAssumptions())
                // 用户自己确认过的口径：卡面「已确认口径」区块直接读这一项， 为空时前端整块不渲染（与"答过但没显示"必须能区分）
                .confirmed(outcome.getConfirmed())
                .notes(outcome.getNotes())
                .clarify(toClarify(answer.getClarify()))
                .clarifying(clarifying)
                .cacheHit(outcome.isCacheHit())
                .elapsedMs(outcome.getElapsedMillis())
                // 只有预览路径会给；其它路径 outcome.getPlanId() 是 null
                .planId(outcome.getPlanId())
                // 预览必须要求确认：前端 route() 的顺序是 blocked → clarifyId → needConfirm → planId。
                .needConfirm(outcome.getStatus() == AskStatusEnumVO.PREVIEW)
                .blocked(outcome.getStatus() == AskStatusEnumVO.REFUSED)
                .clarifyId(clarifyId)
                .summary(answer.getText())
                .reasons(outcome.getNotes())
                .suggestions(List.of())
                .drillable(drillable)
                .drillToken(drillToken)
                .build();
    }

    private List<ClarifyItemDTO> toClarify(List<FreeformClarifyVO> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        return source.stream()
                .map(item -> ClarifyItemDTO.builder()
                        .id(item.getId())
                        .question(item.getQuestion())
                        .options(item.getOptions())
                        .allowFreeText(item.isAllowFreeText())
                        .build())
                .toList();
    }

    /** 失败时给用户的建议取 最后一条 过程说明。 */
    private String lastNote(List<String> notes) {
        if (notes == null || notes.isEmpty()) {
            return null;
        }
        return notes.get(notes.size() - 1);
    }

    /** 图表选型提示。 */
    private VizHintDTO buildVizHint(vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO ir,
                                    List<String> columns, List<String> metricCols) {        // 1) 没有指标列：这是"取值清单"，不是图表
        if (metricCols == null || metricCols.isEmpty()) {
            return VizHintDTO.builder().kind("none").reason("这次只列取值，没有可画的数值").build();
        }

        // 2) 维度 = 列 - 指标列
        List<String> dimCols = new java.util.ArrayList<>();
        for (String c : columns == null ? List.<String>of() : columns) {
            if (!metricCols.contains(c)) {
                dimCols.add(c);
            }
        }

        // 3) 两个以上维度交叉：一维轴表达不了。
        if (dimCols.size() >= 2) {
            return VizHintDTO.builder().kind("none")
                    .reason("结果按 " + dimCols.size() + " 个维度交叉分组，一维图表表达不了，请看表格")
                    .build();
        }

        // 4) 单维度：按名前缀判时序/分档。
        String dim = dimCols.isEmpty() ? "" : dimCols.get(0);
        boolean bucket = dim.startsWith("bk_");
        boolean time = dim.startsWith("dt_");

        // 5) 占比：只有 IR 里真的带了 RATIO_TO_TOTAL 才算。
        boolean ratio = ir != null && ir.getMetrics() != null && ir.getMetrics().stream()
                .anyMatch(m -> m.hasPost() && "RATIO_TO_TOTAL".equals(m.getPost().getOp()));

        String kind = time ? "line" : (ratio && !bucket ? "donut" : "bar");
        return VizHintDTO.builder().kind(kind).reason(null).build();
    }

    private boolean nonEmpty(List<String> list) {
        return list != null && !list.isEmpty();
    }

    /** 时间范围的人话文案。 */
    private String timeTextOf(vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO ir) {
        if (ir == null || ir.getTimeRange() == null) {
            return "全部时间";
        }
        String from = ir.getTimeRange().getFrom();
        String to = ir.getTimeRange().getTo();
        if (StringUtils.isBlank(from) && StringUtils.isBlank(to)) {
            return "全部时间";
        }
        return (StringUtils.isBlank(from) ? "不限" : from) + " ~ "
                + (StringUtils.isBlank(to) ? "不限" : to);
    }

    /** 从结果列名里挑出"指标列"的原始名（无 IR 时的兜底，见 toResponse）。 */
    private List<String> rawMetricNames(List<String> columns,
                                        java.util.Map<String, String> labelMap) {
        List<String> out = new java.util.ArrayList<>();
        for (String c : columns == null ? List.<String>of() : columns) {
            if (c == null || c.isBlank()) {
                continue;
            }
            // 时间/分档前缀是 CLI 维度，不可能是指标
            if (c.startsWith("dt_") || c.startsWith("bk_")) {
                continue;
            }
            // 无法反查中文名的列不认定为指标（宁可少画）
            if (!labelMap.containsKey(c)) {
                continue;
            }
            out.add(c);
        }
        return out;
    }
}
