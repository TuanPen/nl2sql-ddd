package vip.changpeng.nl2sql.cases.feedback.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackSubmitDTO;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.TriagePatchDTO;
import vip.changpeng.nl2sql.api.dto.admin.TriageQueueItemDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.feedback.IFeedbackCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.feedback.adapter.repository.IFeedbackRepository;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.feedback.model.entity.FeedbackEntity;
import vip.changpeng.nl2sql.domain.feedback.model.valobj.FeedbackVerdictEnumVO;
import vip.changpeng.nl2sql.domain.monitor.adapter.repository.IQueryLogRepository;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogBriefVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogViewEnumVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.TriageStatusEnumVO;
import vip.changpeng.nl2sql.types.common.FeedbackConstants;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.List;

/** 反馈闭环用例。 */
@Service
public class FeedbackCaseImpl implements IFeedbackCase {

    private static final Logger log = LoggerFactory.getLogger(FeedbackCaseImpl.class);

    private static final String HINT_VERDICT = "可用取值：WRONG_ANSWER / WRONG_CALIBER / TOO_SLOW / GOOD";

    private static final String HINT_TRIAGE = "可用取值：NEW / ACKED / FIXED / IGNORED";

    private static final String HINT_VIEW = "可用取值：QUESTIONED（有负面判断）/ FAILED（outcome 非 OK）";

    private final IQueryLogRepository queryLogRepository;

    private final IFeedbackRepository feedbackRepository;

    private final DatasetGuard datasetGuard;

    public FeedbackCaseImpl(IQueryLogRepository queryLogRepository,
                            IFeedbackRepository feedbackRepository,
                            DatasetGuard datasetGuard) {
        this.queryLogRepository = queryLogRepository;
        this.feedbackRepository = feedbackRepository;
        this.datasetGuard = datasetGuard;
    }

    @Override
    public FeedbackViewDTO submit(Long actingTenantId, FeedbackSubmitDTO dto) {
        FeedbackVerdictEnumVO verdict = FeedbackVerdictEnumVO.of(dto.getVerdict());
        if (verdict == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "反馈类型不合法：" + dto.getVerdict(), HINT_VERDICT);
        }
        QueryLogBriefVO brief = requireLog(dto.getQueryLogId(), actingTenantId);
        return doSubmit(brief, verdict, dto.getComment());
    }

    @Override
    public FeedbackViewDTO submitForApp(Long appId, FeedbackSubmitDTO dto) {
        FeedbackVerdictEnumVO verdict = FeedbackVerdictEnumVO.of(dto.getVerdict());
        if (verdict == null) {
            // 抛开放平台的异常而不是 AppException：它落在 openapi 包， 那边的 advice 不认识 AppException，会走兜底变成 500
            throw OpenApiException.invalidRequest("反馈类型不合法：" + dto.getVerdict(), HINT_VERDICT);
        }
        if (dto.getQueryLogId() == null) {
            throw OpenApiException.invalidRequest("缺少 queryLogId",
                    "由问答响应里的 queryLogId 字段原样带回，不要自己拼");
        }
        QueryLogBriefVO brief = queryLogRepository.findBriefForApp(dto.getQueryLogId(), appId);
        if (brief == null) {
            // 不存在与不属于本应用同一个回答：403 会确认"这个 id 存在"
            throw OpenApiException.notFound("问答日志不存在或不属于本应用",
                    "只对本应用自己发起的问答打分；queryLogId 来自那次问答的响应");
        }
        return doSubmit(brief, verdict, dto.getComment());
    }

    /** 两条入口共用的落库与回读。 */
    private FeedbackViewDTO doSubmit(QueryLogBriefVO brief, FeedbackVerdictEnumVO verdict,
                                     String rawComment) {
        String comment = normalizeComment(rawComment);
        feedbackRepository.submit(brief.getId(), brief.getTenantId(), verdict, comment);
        log.info("反馈已记录: queryLogId={} verdict={} tenant={}", brief.getId(),
                verdict.getCode(), brief.getTenantId());
        return feedbackRepository.findByQueryLogId(brief.getId()).stream()
                .filter(item -> verdict == item.getVerdict())
                .findFirst()
                .map(this::toView)
                .orElseGet(() -> toView(FeedbackEntity.builder()
                        .queryLogId(brief.getId())
                        .verdict(verdict)
                        .comment(comment)
                        .build()));
    }

    @Override
    public List<FeedbackViewDTO> listByQueryLog(Long queryLogId, Long actingTenantId) {
        QueryLogBriefVO brief = requireLog(queryLogId, actingTenantId);
        return feedbackRepository.findByQueryLogId(brief.getId()).stream()
                // 库里万一有一个拼错的判断，跳过而不是让整页打不开
                .filter(item -> item.getVerdict() != null)
                .map(this::toView)
                .toList();
    }

    @Override
    public List<TriageQueueItemDTO> queue(String datasetCode, Long actingTenantId, String view,
                                          String triageStatus, Integer limit) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        QueryLogViewEnumVO scope = resolveView(view);
        TriageStatusEnumVO status = null;
        if (StringUtils.isNotBlank(triageStatus)) {
            status = TriageStatusEnumVO.of(triageStatus);
            if (status == null) {
                throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                        "处理状态不合法：" + triageStatus, HINT_TRIAGE);
            }
        }
        int max = normalizeLimit(limit);
        List<QueryLogBriefVO> rows = scope == QueryLogViewEnumVO.FAILED
                ? queryLogRepository.listFailed(dataset.getCode(), dataset.getTenantId(), status, max)
                : queryLogRepository.listWithNegativeFeedback(dataset.getCode(), dataset.getTenantId(), status, max);
        return rows.stream()
                .map(this::toItem)
                .toList();
    }

    @Override
    public TriageQueueItemDTO triage(Long queryLogId, Long actingTenantId, TriagePatchDTO dto) {
        QueryLogBriefVO brief = requireLog(queryLogId, actingTenantId);

        TriageStatusEnumVO target = TriageStatusEnumVO.of(dto.getStatus());
        if (target == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "处理状态不合法：" + dto.getStatus(), HINT_TRIAGE);
        }

        TriageStatusEnumVO current = brief.getTriageStatus();
        if (!current.canTransitionTo(target)) {
            throw new AppException(MetaErrorStageEnumVO.TRIAGE.getCode(),
                    current.getInfo() + " 不能流转到 " + target.getInfo(),
                    current == TriageStatusEnumVO.FIXED || current == TriageStatusEnumVO.IGNORED
                            ? "已修复 / 不处理是终态：复查失败会自动回到待处理，不需要手动改回"
                            : "允许的流转：待处理→已确认/已修复/不处理，已确认→已修复/不处理");
        }

        String note = StringUtils.trimToNull(dto.getNote());
        if (target.requiresNote() && note == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "标记为「" + target.getInfo() + "」必须填写理由", "理由写进 triage_note，供以后回看为什么放过它");
        }

        int rows = queryLogRepository.applyTriage(brief.getId(), brief.getTenantId(),
                current, target, note, dto.getFixRef());
        if (rows == 0) {
            throw new AppException(MetaErrorStageEnumVO.TRIAGE.getCode(),
                    "这条日志的状态已被他人改动", "刷新后重试；不要覆盖别人的处理结论");
        }
        log.info("问题流转: queryLogId={} {} -> {} tenant={}", brief.getId(), current.getCode(),
                target.getCode(), brief.getTenantId());
        return toItem(queryLogRepository.findBrief(brief.getId()));
    }

    // 归属

    /** 取日志并判越权。 */
    private QueryLogBriefVO requireLog(Long queryLogId, Long actingTenantId) {
        if (queryLogId == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少 queryLogId");
        }
        QueryLogBriefVO brief = queryLogRepository.findBrief(queryLogId);
        if (brief == null || !TenantConstants.canAct(brief.getTenantId(), actingTenantId)) {
            if (brief != null) {
                log.warn("越权访问问答日志: id={} owner={} acting={}", queryLogId, brief.getTenantId(),
                        TenantConstants.actingAs(actingTenantId));
            }
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "问答日志不存在：" + queryLogId);
        }
        return brief;
    }

    // 映射

    /** 解析列表视角；缺省为"被质疑"。 */
    private QueryLogViewEnumVO resolveView(String raw) {
        if (StringUtils.isBlank(raw)) {
            return QueryLogViewEnumVO.QUESTIONED;
        }
        QueryLogViewEnumVO view = QueryLogViewEnumVO.of(raw);
        if (view == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "列表视角不合法：" + raw, HINT_VIEW);
        }
        return view;
    }

    /** 截断补充说明。 */
    private String normalizeComment(String comment) {
        String trimmed = StringUtils.trimToNull(comment);
        if (trimmed == null || trimmed.length() <= FeedbackConstants.COMMENT_MAX_LENGTH) {
            return trimmed;
        }
        int end = FeedbackConstants.COMMENT_MAX_LENGTH;
        if (Character.isHighSurrogate(trimmed.charAt(end - 1))) {
            end--;
        }
        return trimmed.substring(0, end);
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return FeedbackConstants.QUEUE_DEFAULT_LIMIT;
        }
        return Math.min(limit, FeedbackConstants.QUEUE_MAX_LIMIT);
    }

    private FeedbackViewDTO toView(FeedbackEntity entity) {
        FeedbackVerdictEnumVO verdict = entity.getVerdict();
        return FeedbackViewDTO.builder()
                .queryLogId(entity.getQueryLogId())
                .verdict(verdict == null ? null : verdict.getCode())
                .verdictInfo(verdict == null ? null : verdict.getInfo())
                .comment(entity.getComment())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    private TriageQueueItemDTO toItem(QueryLogBriefVO brief) {
        return TriageQueueItemDTO.builder()
                .id(brief.getId())
                .datasetCode(brief.getDatasetCode())
                .question(brief.getQuestion())
                .outcome(brief.getOutcome())
                .stage(brief.getStage())
                .error(brief.getError())
                .metric(brief.getMetric())
                .createdAt(brief.getCreatedAt())
                .triageStatus(brief.getTriageStatus().getCode())
                .triageNote(brief.getTriageNote())
                .fixRef(brief.getFixRef())
                .verdicts(brief.getVerdicts())
                .build();
    }
}
