package vip.changpeng.nl2sql.cases.meta.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaIssueDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricDraftDiagnosisDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetricSuggestionDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IMetaMetricCase;
import vip.changpeng.nl2sql.cases.meta.IMetricMiningCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMiningSampleRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftDiagnosisVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMiningResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricSuggestionVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MiningSampleVO;
import vip.changpeng.nl2sql.domain.meta.service.IDerivedMetricSuggestionService;
import vip.changpeng.nl2sql.domain.meta.service.IMetricMiningService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 指标候选用例：取样本 → 挖掘 → 转视图；采纳走既有的单条写入用例。 */
@Service
public class MetricMiningCaseImpl implements IMetricMiningCase {

    private static final Logger log = LoggerFactory.getLogger(MetricMiningCaseImpl.class);

    /** 默认窗口，与领域层的默认值一致 */
    private static final int DEFAULT_DAYS = 30;

    /** 窗口上限：再长会把早已改掉的写法也算进来 */
    private static final int MAX_DAYS = 90;

    /** 单次最多解析多少条 SQL：解析要跑 Calcite，条数直接决定这个接口的耗时 */
    private static final int SCAN_LIMIT = 500;

    private final DatasetGuard datasetGuard;

    private final IMiningSampleRepository miningSampleRepository;

    private final IMetricMiningService metricMiningService;

    private final IDerivedMetricSuggestionService derivedMetricSuggestionService;

    private final IMetaRepository metaRepository;

    private final IMetaMetricCase metaMetricCase;

    public MetricMiningCaseImpl(DatasetGuard datasetGuard,
                                IMiningSampleRepository miningSampleRepository,
                                IMetricMiningService metricMiningService,
                                IDerivedMetricSuggestionService derivedMetricSuggestionService,
                                IMetaRepository metaRepository,
                                IMetaMetricCase metaMetricCase) {
        this.datasetGuard = datasetGuard;
        this.miningSampleRepository = miningSampleRepository;
        this.metricMiningService = metricMiningService;
        this.derivedMetricSuggestionService = derivedMetricSuggestionService;
        this.metaRepository = metaRepository;
        this.metaMetricCase = metaMetricCase;
    }

    @Override
    public List<MetricDraftDTO> drafts(String datasetCode, Long actingTenantId, int days) {
        return mine(datasetCode, actingTenantId, days).getDrafts().stream()
                .map(this::toDraftDTO)
                .toList();
    }

    @Override
    public MetricDraftDiagnosisDTO diagnosis(String datasetCode, Long actingTenantId, int days) {
        return toDiagnosisDTO(mine(datasetCode, actingTenantId, days).getDiagnosis());
    }

    @Override
    public List<MetricSuggestionDTO> suggestions(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        SemanticModelAggregate model = metaRepository.load(datasetCode, dataset.getTenantId());
        return derivedMetricSuggestionService.suggest(model).stream()
                .map(this::toSuggestionDTO)
                .toList();
    }

    @Override
    public Map<String, Object> adoptDrafts(String datasetCode, Long actingTenantId, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "没有选中任何草稿", "在请求体里带上 codes 数组");
        }
        // 重新挖掘一次而不是让前端回传表达式：表达式只能来自服务端的当前视图， 否则这个接口就成了任意 SQL 片段的写入口
        Map<String, MetricDraftVO> byCode = new LinkedHashMap<>();
        for (MetricDraftVO draft : mine(datasetCode, actingTenantId, DEFAULT_DAYS).getDrafts()) {
            byCode.put(draft.getCode(), draft);
        }
        List<String> unknown = codes.stream().filter(code -> !byCode.containsKey(code)).toList();
        if (!unknown.isEmpty()) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "草稿已失效：" + String.join("、", unknown),
                    "草稿按当前日志实时聚类，窗口或日志变了编码就对不上；请刷新草稿列表重选");
        }

        int adopted = 0;
        List<Map<String, String>> failed = new ArrayList<>();
        for (String code : codes) {
            MetricDraftVO draft = byCode.get(code);
            MetaMetricSaveResultDTO result = metaMetricCase.create(datasetCode, actingTenantId,
                    toSaveDTO(draft));
            if (result.isSaved()) {
                adopted++;
            } else {
                failed.add(Map.of("code", code, "reason", firstMessage(result)));
            }
        }
        log.info("采纳指标草稿: dataset={} 提交 {} 条, 成功 {} 条, 失败 {} 条",
                datasetCode, codes.size(), adopted, failed.size());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("adopted", adopted);
        if (!failed.isEmpty()) {
            out.put("failed", failed);
        }
        return out;
    }

    // 内部

    private MetricMiningResultVO mine(String datasetCode, Long actingTenantId, int days) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        Long tenantId = dataset.getTenantId();
        int window = days <= 0 ? DEFAULT_DAYS : Math.min(days, MAX_DAYS);
        List<MiningSampleVO> samples =
                miningSampleRepository.recentSamples(datasetCode, tenantId, window, SCAN_LIMIT);
        SemanticModelAggregate model = metaRepository.load(datasetCode, tenantId);
        // 这条日志是排查"挖不出东西"的起点：取数条件一旦与预期不符（租户、窗口、行数门槛）， 现象是"接口 200 但永远是空的"，而没有任何地方会报错
        log.info("指标挖掘: dataset={} ownerTenant={} acting={} window={}d limit={} samples={}",
                datasetCode, tenantId, actingTenantId, window, SCAN_LIMIT, samples.size());
        return metricMiningService.mine(samples, model, window);
    }

    private MetaMetricSaveDTO toSaveDTO(MetricDraftVO draft) {
        MetaMetricSaveDTO dto = new MetaMetricSaveDTO();
        dto.setCode(draft.getCode());
        dto.setBizName(draft.getBizName());
        dto.setExpr(draft.getExpr());
        dto.setRequires(draft.getRequires());
        dto.setAliases(List.of());
        dto.setUnit("");
        dto.setDescription(descriptionOf(draft));
        // 口径留空是刻意的：草稿证明"这句话被反复问过"，不证明"口径对"。
        dto.setCaliberDesc("");
        dto.setReviewed(false);
        return dto;
    }

    private String descriptionOf(MetricDraftVO draft) {
        return "由问答日志聚类生成（通道B独立重写 " + draft.getFreeformHits()
                + " 次 / 通道A不同问句 " + draft.getIrDistinctQuestions() + " 个），口径待确认";
    }

    private String firstMessage(MetaMetricSaveResultDTO result) {
        if (result.getIssues() == null || result.getIssues().isEmpty()) {
            return "自检未通过";
        }
        MetaIssueDTO first = result.getIssues().get(0);
        return first.getMessage() == null ? "自检未通过" : first.getMessage();
    }

    private MetricDraftDTO toDraftDTO(MetricDraftVO vo) {
        return MetricDraftDTO.builder()
                .code(vo.getCode())
                .bizName(vo.getBizName())
                .expr(vo.getExpr())
                .requires(vo.getRequires())
                .groupByColumns(vo.getGroupByColumns())
                .filterColumns(vo.getFilterColumns())
                .freeformHits(vo.getFreeformHits())
                .irDistinctQuestions(vo.getIrDistinctQuestions())
                .score(vo.getScore())
                .sampleQuestions(vo.getSampleQuestions())
                .note(vo.getNote())
                .confidence(vo.getConfidence() == null ? null : vo.getConfidence().getCode())
                .confidenceDesc(vo.getConfidence() == null ? null : vo.getConfidence().getDesc())
                .build();
    }

    private MetricDraftDiagnosisDTO toDiagnosisDTO(MetricDraftDiagnosisVO vo) {
        return MetricDraftDiagnosisDTO.builder()
                .windowDays(vo.getWindowDays())
                .scannedLogs(vo.getScannedLogs())
                .aggregatedSqls(vo.getAggregatedSqls())
                .candidateGroups(vo.getCandidateGroups())
                .belowThreshold(vo.getBelowThreshold())
                .alreadyExists(vo.getAlreadyExists())
                .kept(vo.getKept())
                .conclusion(vo.getConclusion())
                .nextAction(vo.getNextAction())
                .build();
    }

    private MetricSuggestionDTO toSuggestionDTO(MetricSuggestionVO vo) {
        return MetricSuggestionDTO.builder()
                .code(vo.getCode())
                .bizName(vo.getBizName())
                .expr(vo.getExpr())
                .requires(vo.getRequires())
                .unit(vo.getUnit())
                .caliberDesc(vo.getCaliberDesc())
                .description(vo.getDescription())
                .rationale(vo.getRationale())
                .numeratorColumn(vo.getNumeratorColumn())
                .denominatorColumn(vo.getDenominatorColumn())
                .higherIsBetter(vo.isHigherIsBetter())
                .recognized(vo.isRecognized())
                .build();
    }
}
