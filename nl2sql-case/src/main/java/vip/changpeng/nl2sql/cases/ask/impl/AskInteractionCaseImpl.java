package vip.changpeng.nl2sql.cases.ask.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.api.dto.ask.ClarifyItemDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.cases.ask.IAskInteractionCase;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeLabelResolver;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 澄清续问与结果行下钻。 */
@Service
public class AskInteractionCaseImpl implements IAskInteractionCase {

    /** 与旧工程一致：最多两轮，第三轮直接给可解释的拒答而不是无限追问 */
    private static final int MAX_CLARIFY_ROUNDS = 2;

    /** 补充信息拼进问句的长度上限，防止多轮之后 prompt 滚雪球 */
    private static final int MAX_COMPOSED_QUESTION = 460;

    private final IAskHandlePort handlePort;

    private final IAskCase askCase;

    private final IDatasetRepository datasetRepository;

    private final IDatasourceRepository datasourceRepository;

    private final IMetaRepository metaRepository;

    private final IIrValidateService validateService;

    private final ISqlCompileService compileService;

    private final IPlanStorePort planStore;

    public AskInteractionCaseImpl(IAskHandlePort handlePort, IAskCase askCase,
                                  IDatasetRepository datasetRepository,
                                  IDatasourceRepository datasourceRepository,
                                  IMetaRepository metaRepository,
                                  IIrValidateService validateService,
                                  ISqlCompileService compileService,
                                  IPlanStorePort planStore) {
        this.handlePort = handlePort;
        this.askCase = askCase;
        this.datasetRepository = datasetRepository;
        this.datasourceRepository = datasourceRepository;
        this.metaRepository = metaRepository;
        this.validateService = validateService;
        this.compileService = compileService;
        this.planStore = planStore;
    }

    // 澄清

    @Override
    public AskResultDTO clarify(String clarifyId, List<ClarifyAnswer> answers,
                                Long actingTenantId, boolean actorSuperAdmin, String sessionId) {
        if (StringUtils.isBlank(clarifyId)) {
            return fail(AskErrorStageEnumVO.INPUT, "缺少 clarifyId", "从澄清卡的响应里取 clarifyId");
        }
        IAskHandlePort.ClarifySession session = handlePort.loadClarify(clarifyId, actingTenantId)
                .orElse(null);
        if (session == null) {
            return fail(AskErrorStageEnumVO.INPUT, "这次补充信息已过期，请重新提问",
                    "澄清会话 10 分钟有效，且不跨数据集");
        }
        List<String> lines = new ArrayList<>(
                session.getAnswers() == null ? List.of() : session.getAnswers());
        List<String> questions = session.getQuestions() == null ? List.of() : session.getQuestions();
        if (answers != null) {
            for (ClarifyAnswer answer : answers) {
                if (answer == null || StringUtils.isBlank(answer.getValue())) {
                    continue;
                }
                lines.add("问：" + questionOf(answer.getId(), questions)
                        + "　答：" + answer.getValue().trim());
            }
        }
        if (lines.isEmpty()) {
            return fail(AskErrorStageEnumVO.INPUT, "请至少回答一个问题",
                    "澄清卡上填一个答案再提交");
        }
        // 只保留最近 6 条：多轮之后把整段历史都拼进去会让 prompt 越滚越长
        if (lines.size() > 6) {
            lines = new ArrayList<>(lines.subList(lines.size() - 6, lines.size()));
        }
        String composed = session.getQuestion() + "（补充：" + String.join("；", lines) + "）";
        if (composed.length() > MAX_COMPOSED_QUESTION) {
            composed = composed.substring(0, MAX_COMPOSED_QUESTION);
        }

        AskRequestDTO request = new AskRequestDTO();
        request.setDatasetCode(session.getDatasetCode());
        request.setQuestion(composed);
        // 用户这几轮答过的口径一起带进去：拼进问句是给卡面与日志看的， 而提示词要的是"已确认前提"这个独立列表——不带的话，A 答不了降级到 B 时 模型看不到用户已经定过的口径，会重新问一遍或者自己猜一个
        request.setConfirmed(lines);
        // datasetCode 来自句柄（服务端签发），身份来自当前请求线程的真实调用方。
        request.setActorTenantId(actingTenantId);
        request.setActorSuperAdmin(actorSuperAdmin);
        request.setPlanOnly(true);
        request.setSessionId(sessionId);

        AskResultDTO result = askCase.ask(request);
        if (result.failed() || result.getData() == null || !result.getData().isClarifying()) {
            // 成稿了：响应里带 planId，前端 route() 会直接执行
            return result;
        }
        if (session.getRound() + 1 >= MAX_CLARIFY_ROUNDS) {
            // 第三轮还问不出来就别再问了，给一个能行动的结论
            AskResponseDTO blocked = result.getData().toBuilder()
                    .clarifyId(null).clarifying(false).clarify(List.of())
                    .status("refused").statusText("无法确定口径").blocked(true)
                    .answer("补充信息之后仍无法确定口径，请换一种问法，或到语义层补上对应的指标/列")
                    .build();
            return AskResultDTO.ok(blocked);
        }
        List<String> nextQuestions = result.getData().getClarify() == null ? List.of()
                : result.getData().getClarify().stream().map(ClarifyItemDTO::getQuestion).toList();
        String nextId = handlePort.saveClarify(IAskHandlePort.ClarifySession.builder()
                .tenantId(session.getTenantId())
                .datasetCode(session.getDatasetCode())
                .question(session.getQuestion())
                .round(session.getRound() + 1)
                .questions(nextQuestions)
                .answers(lines)
                .build());
        result.getData().setClarifyId(nextId);
        return result;
    }

    /** 澄清项 id 翻回问题原文；不认识的 id 按「补充说明」收下，不丢用户的回答 */
    private String questionOf(String id, List<String> questions) {
        if (StringUtils.isNotBlank(id)) {
            String digits = id.replaceAll("\\D", "");
            if (!digits.isEmpty()) {
                try {
                    int index = Integer.parseInt(digits);
                    if (index >= 0 && index < questions.size()) {
                        return questions.get(index);
                    }
                } catch (NumberFormatException ignored) {
                    // 落到「补充说明」
                }
            }
        }
        return "补充说明";
    }

    // 下钻

    @Override
    public AskResultDTO drill(String token, String column, String value, Long actingTenantId) {
        if (StringUtils.isBlank(token) || StringUtils.isBlank(column) || value == null) {
            return fail(AskErrorStageEnumVO.INPUT, "下钻缺少 token / column / value",
                    "从结果帧里取 drillToken，点表格单元格时把列名与该格的值一起传来");
        }
        IAskHandlePort.DrillSession session = handlePort.loadDrill(token, actingTenantId)
                .orElse(null);
        if (session == null || session.getIr() == null) {
            return fail(AskErrorStageEnumVO.INPUT, "下钻已过期，请重新提问",
                    "下钻基态 30 分钟有效，且不跨数据集");
        }
        QueryIRVO base = session.getIr();
        String rawColumn = reverseLabel(column, session.getLabels());
        DimensionVO target = null;
        for (DimensionVO dim : base.getDimensions()) {
            if (dim == null) {
                continue;
            }
            String alias = dim.alias();
            if (rawColumn.equals(alias) || rawColumn.equals(dim.getField())
                    || rawColumn.equals(Identifiers.columnPart(dim.getField()))) {
                target = dim;
                break;
            }
        }
        if (target == null || target.bucketized()) {
            return fail(AskErrorStageEnumVO.INPUT, "这一列不能下钻：" + column,
                    "数值分档列不能下钻；普通维度与时间粒度维度可以");
        }

        DimensionVO drillTarget = target;

        // ── 分派：时间维度与普通维度是两种下钻语义 ── 普通维度：加等值过滤 region='宁波'，然后把这个维度从分组里去掉。
        boolean isTimeDrill = target.getGrain() != null;
        List<FilterVO> filters = new ArrayList<>(
                base.getFilters() == null ? List.of() : base.getFilters());
        TimeRangeVO nextTimeRange = base.getTimeRange();

        if (isTimeDrill) {
            TimeLabelResolver.Range range =
                    TimeLabelResolver.resolve(target.getGrain(), value);
            if (range == null) {
                return fail(AskErrorStageEnumVO.INPUT,
                        "无法把「" + value + "」解析成时间区间",
                        "该列的粒度是 " + target.getGrain()
                                + "，期望形如 2026-01（月）/ 2026（年）/ 2026-Q1（季）");
            }
            // 时间区间与既有的时间范围取交集语义：下钻是"在已看的时间窗里再看细"
            nextTimeRange = new TimeRangeVO(
                    target.getField(),
                    range.getFrom().toString(),
                    range.getTo().toString());
        } else {
            filters.add(new FilterVO(drillTarget.getField(), "EQ", List.of(value)));
        }

        // 被点维度已筛成单值：普通维度要移除它（再按它分组只有一组）。
        List<DimensionVO> dims;
        if (isTimeDrill) {
            TimeGrainEnumVO nextGrain = finerThan(target.grainEnum());
            if (nextGrain == null) {
                return fail(AskErrorStageEnumVO.INPUT,
                        "「" + column + "」已经是最细粒度，无法继续下钻",
                        "按" + target.grainEnum().getInfo() + "聚合后，没有更细的时间粒度");
            }
            dims = base.getDimensions().stream()
                    .map(dim -> dim == drillTarget
                            ? new DimensionVO(dim.getField(), nextGrain.getCode())
                            : dim)
                    .toList();
        } else {
            dims = base.getDimensions().stream()
                    .filter(dim -> dim != drillTarget).toList();
        }

        String orderBy = base.getOrderBy();
        if (orderBy != null && orderBy.equals(target.alias())) {
            orderBy = null;
        }
        QueryIRVO next = base.withFiltersAndDimensions(filters, dims, orderBy)
                .withTimeRange(nextTimeRange);

        DatasetEntity dataset = datasetRepository.findByCode(session.getDatasetCode());
        if (dataset == null || !dataset.usable()) {
            return fail(AskErrorStageEnumVO.DATASET, "数据集不存在或已停用",
                    "刷新页面后重新提问");
        }
        DatasourceEntity datasource = datasourceRepository.findById(dataset.getDatasourceId());
        if (datasource == null || !datasource.usable()) {
            return fail(AskErrorStageEnumVO.CONFIG, "数据源不可用", "检查数据源配置与启用状态");
        }
        SqlDialectEnumVO dialect = SqlDialectEnumVO.fromJdbcUrl(datasource.getJdbcUrl());
        if (dialect == null) {
            return fail(AskErrorStageEnumVO.CONFIG, "无法判断数据库方言", "检查数据源 JDBC URL");
        }
        SemanticModelAggregate model = metaRepository.load(session.getDatasetCode(), session.getTenantId());
        if (model == null || model.isEmpty()) {
            return fail(AskErrorStageEnumVO.DATASET, "语义层为空", "先到管理台维护元数据");
        }
        IrValidateResultVO validated = validateService.validate(next, model, session.getQuestion());
        if (validated == null || validated.hasBlockingIssue() || !validated.executable()
                || validated.getIr() == null) {
            return fail(AskErrorStageEnumVO.EXEC, "下钻条件不合法，无法编译",
                    "换一列或换一个值再试");
        }
        CompiledSqlVO compiled = compileService.compile(validated.getIr(), model, dialect);
        // 问句里写中文名：传进来的 column 可能是 SQL 别名（region）， 直接拼进问句会变成"下钻：region = 宁波"——把物理列名摊给用户看。
        String columnLabel = column;
        if (session.getLabels() != null) {
            String cn = session.getLabels().get(column);
            if (cn != null && !cn.isBlank()) {
                columnLabel = cn;
            }
        }
        String question = session.getQuestion() + "（下钻：" + columnLabel + " = " + value + "）";

        // 文案分两种：时间维度下钻不是"加等值筛选"，而是"按时间区间 + 粒度细化"。
        String drillSummary;
        String drillAnswer;
        String drillReason;
        if (isTimeDrill) {
            TimeGrainEnumVO nextGrain = finerThan(target.grainEnum());
            String grainLabel = nextGrain == null ? "更细粒度" : "按" + nextGrain.getInfo();
            drillSummary = "把「" + columnLabel + "」从"
                    + target.grainEnum().getInfo() + "细化到"
                    + (nextGrain == null ? "更细粒度" : nextGrain.getInfo())
                    + "，并限定在 " + value;
            drillAnswer = "已把「" + columnLabel + "」细化到" + grainLabel
                    + "并限定在 " + value + "，请确认后执行";
            drillReason = "时间维度下钻不重新调用模型：把时间区间限定到 " + value
                    + "，同时把分组粒度换细一层（不改指标口径）";
        } else {
            drillSummary = "在上一轮结果上加了 " + columnLabel + " = " + value;
            drillAnswer = "已按「" + columnLabel + " = " + value + "」收窄上一步的结果，请确认后执行";
            drillReason = "下钻不重新调用模型，只在这条已确认的计划上加一个等值筛选";
        }

        String planId = planStore.save(IPlanStorePort.StoredPlan.builder()
                .tenantId(session.getTenantId())
                .datasourceId(datasource.getId())
                .sql(compiled.getSql())
                .params(compiled.getParams())
                .selectColumns(compiled.getSelectColumns())
                .datasetCode(session.getDatasetCode())
                .ir(validated.getIr())
                .question(question)
                .createdAt(System.currentTimeMillis())
                .build());

        // 下钻一定会回到确认卡：新 SQL 没人看过，直接执行等于跳过核对
        AskResponseDTO preview = AskResponseDTO.builder()
                .question(question)
                .status("preview")
                .statusText("下钻计划已生成，待确认执行")
                .channel("ir")
                // 三处都用 columnLabel 而不是 column：确认卡这一屏是给用户看的， 出现 region 这种物理列名会让人怀疑"它是不是查错了列"
                .answer(drillAnswer)
                .summary(drillSummary)
                .needConfirm(true)
                .planId(planId)
                .sql(compiled.getSql())
                .reasons(List.of(drillReason))
                .assumptions(List.of())
                .notes(List.of())
                .clarify(List.of())
                .columns(List.of())
                .rows(List.of())
                .labels(Map.of())
                .drillable(List.of())
                .build();
        return AskResultDTO.ok(preview);
    }

    /** 前端点的是中文表头时翻回原始列名；labels 是「原始列名 → 中文」 */
    private String reverseLabel(String column, Map<String, String> labels) {
        if (labels != null) {
            for (Map.Entry<String, String> entry : labels.entrySet()) {
                if (column.equals(entry.getValue())) {
                    return entry.getKey();
                }
            }
        }
        return column;
    }

    /** 比给定粒度细一档的时间粒度；已是最细（DAY）返回 null。 */
    private TimeGrainEnumVO finerThan(TimeGrainEnumVO current) {
        if (current == null) {
            return null;
        }
        return switch (current) {
            case YEAR -> TimeGrainEnumVO.QUARTER;
            case QUARTER -> TimeGrainEnumVO.MONTH;
            case MONTH -> TimeGrainEnumVO.DAY;
            default -> null;   // DAY / WEEK 已是最细
        };
    }

    private AskResultDTO fail(AskErrorStageEnumVO stage, String error, String hint) {
        return AskResultDTO.fail(AskFailureDTO.builder()
                .stage(stage.name()).error(error).hint(hint).build());
    }
}
