package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.feedback.model.valobj.FeedbackVerdictEnumVO;
import vip.changpeng.nl2sql.domain.monitor.adapter.repository.IQueryLogRepository;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogBriefVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogDetailVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.TriageStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IQueryLogDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.QueryLogPO;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 问句日志仓储实现：VO → PO → 插入。 */
@Repository
public class QueryLogRepository implements IQueryLogRepository {

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(QueryLogRepository.class);

    /** 单页上限。 */
    private static final int MAX_PAGE_SIZE = 200;

    @Resource
    private IQueryLogDao queryLogDao;

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public QueryLogRepository(com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 参数 Map → JSON 文本。 */
    private String toJson(java.util.Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(params);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            LOG.warn("问句日志的 SQL 参数无法序列化，本列写空: {}", e.getMessage());
            return null;        }
    }

    @Override
    public Long save(QueryLogVO log) {
        QueryLogPO po = new QueryLogPO();
        po.setDatasetId(log.getDatasetCode());
        po.setTenantId(log.getTenantId());
        po.setQuestion(log.getQuestion());
        po.setOutcome(log.getOutcome().getCode());
        po.setStage(log.getStage());
        po.setError(log.getError());
        po.setMetric(log.getMetric());
        po.setSqlText(log.getSqlText());
        // 参数在这一层转 JSON：领域层没有 Jackson（分层约束），PO 的列是 jsonb， mapper 负责 ::jsonb cast。
        po.setSqlParams(toJson(log.getSqlParams()));
        po.setModelVersion(log.getModelVersion());
        po.setRounds(log.getRounds());
        po.setRowCount(log.getRowCount());
        po.setElapsedMs(log.getElapsedMillis());
        po.setCacheHit(log.isCacheHit());
        po.setCacheMissReason(log.getCacheMissReason());
        po.setChannel(log.getChannel());
        po.setClarifyRounds(log.getClarifyRounds());
        po.setModelMode(log.getModelMode());
        po.setPromptTokens(log.getPromptTokens());
        po.setCompletionTokens(log.getCompletionTokens());
        po.setCachedTokens(log.getCachedTokens());
        po.setConfidence(log.getConfidence());
        // 开放平台来源标注。
        po.setAppId(log.getAppId());
        po.setUserRef(log.getUserRef());
        po.setSessionId(log.getSessionId());
        queryLogDao.insert(po);
        return po.getId();
    }

    @Override
    public QueryLogBriefVO findBrief(Long id) {
        if (id == null) {
            return null;
        }
        return toBrief(queryLogDao.selectBrief(id));
    }

    @Override
    public QueryLogBriefVO findBriefForApp(Long id, Long appId) {
        if (id == null || appId == null) {
            return null;
        }
        return toBrief(queryLogDao.selectBriefForApp(id, appId));
    }

    @Override
    public List<QueryLogBriefVO> listWithNegativeFeedback(String datasetCode, Long tenantId,
                                                          TriageStatusEnumVO triageStatus, int limit) {
        String statusCode = triageStatus == null ? null : triageStatus.getCode();
        return queryLogDao.selectWithNegativeFeedback(datasetCode, tenantId, statusCode,
                        FeedbackVerdictEnumVO.positiveCodes(), limit).stream()
                .map(this::toBrief)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public List<QueryLogBriefVO> listFailed(String datasetCode, Long tenantId,
                                            TriageStatusEnumVO triageStatus, int limit) {
        String statusCode = triageStatus == null ? null : triageStatus.getCode();
        return queryLogDao.selectFailed(datasetCode, tenantId, statusCode, limit).stream()
                .map(this::toBrief)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public int applyTriage(Long id, Long tenantId, TriageStatusEnumVO expectedFrom,
                           TriageStatusEnumVO target, String note, String fixRef) {
        return queryLogDao.applyTriage(id, tenantId, expectedFrom.getCode(), target.getCode(),
                StringUtils.trimToNull(note), StringUtils.trimToNull(fixRef));
    }

    private QueryLogBriefVO toBrief(QueryLogPO po) {
        if (po == null) {
            return null;
        }
        return QueryLogBriefVO.builder()
                .id(po.getId())
                .datasetCode(po.getDatasetId())
                .tenantId(po.getTenantId())
                .question(po.getQuestion())
                .outcome(po.getOutcome())
                .stage(po.getStage())
                .error(po.getError())
                .metric(po.getMetric())
                .createdAt(po.getCreatedAt())
                .triageStatus(TriageStatusEnumVO.getByCode(po.getTriageStatus()))
                .triageNote(po.getTriageNote())
                .fixRef(po.getFixRef())
                .verdicts(splitVerdicts(po.getVerdicts()))
                .build();
    }

    /** string_agg 出来的 '|' 拼接串；空串与 null 都归一成空列表 */
    private List<String> splitVerdicts(String raw) {
        if (StringUtils.isBlank(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split("\\|"))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .toList();
    }

    // 管理台观测（管理台补齐）

    @Override
    public QueryLogDetailVO findDetail(Long id, Long tenantId) {
        if (id == null || tenantId == null) {
            return null;
        }
        // 平台超管（0）跨租户读：他的职责就是排查所有租户的问题。
        QueryLogPO po = tenantId == 0L
                ? queryLogDao.selectDetailAnyTenant(id)
                : queryLogDao.selectDetail(id, tenantId);
        return po == null ? null : toDetail(po);
    }

    @Override
    public List<QueryLogBriefVO> page(String datasetCode, Long tenantId, String outcome,
                                      int offset, int limit) {
        return queryLogDao.selectPage(datasetCode, tenantId,
                        org.apache.commons.lang3.StringUtils.trimToNull(outcome),
                        Math.max(0, offset), Math.max(1, Math.min(limit, MAX_PAGE_SIZE)))
                .stream().map(this::toBrief).toList();
    }

    @Override
    public int count(String datasetCode, Long tenantId, String outcome) {
        return queryLogDao.countPage(datasetCode, tenantId,
                org.apache.commons.lang3.StringUtils.trimToNull(outcome));
    }

    @Override
    public List<java.util.Map<String, Object>> dailyStats(String datasetCode, Long tenantId, int days) {
        return queryLogDao.selectDailyStats(datasetCode, tenantId, clampDays(days));
    }

    @Override
    public List<java.util.Map<String, Object>> channelStats(String datasetCode, Long tenantId, int days) {
        return queryLogDao.selectChannelStats(datasetCode, tenantId, clampDays(days));
    }

    /** 天数夹在 1~365。 */
    private int clampDays(int days) {
        return Math.max(1, Math.min(days, 365));
    }

    /** PO → 详情 VO。 */
    private QueryLogDetailVO toDetail(QueryLogPO po) {
        return QueryLogDetailVO.builder()
                .id(po.getId())
                .datasetCode(po.getDatasetId())
                .tenantId(po.getTenantId())
                .question(po.getQuestion())
                .outcome(po.getOutcome())
                .stage(po.getStage())
                .error(po.getError())
                .metric(po.getMetric())
                .sqlText(po.getSqlText())
                .sqlParams(po.getSqlParams())
                .ir(po.getIr())
                .channel(po.getChannel())
                .modelVersion(po.getModelVersion())
                .modelMode(po.getModelMode())
                .rounds(po.getRounds())
                .rowCount(po.getRowCount())
                .elapsedMs(po.getElapsedMs())
                .cacheHit(po.getCacheHit())
                .cacheMissReason(po.getCacheMissReason())
                .clarifyRounds(po.getClarifyRounds())
                .promptTokens(po.getPromptTokens())
                .completionTokens(po.getCompletionTokens())
                .cachedTokens(po.getCachedTokens())
                .confidence(po.getConfidence())
                .triageStatus(TriageStatusEnumVO.getByCode(po.getTriageStatus()))
                .triageNote(po.getTriageNote())
                .createdAt(po.getCreatedAt())
                .build();
    }
}
