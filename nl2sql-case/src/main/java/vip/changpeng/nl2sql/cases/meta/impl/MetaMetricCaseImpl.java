package vip.changpeng.nl2sql.cases.meta.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricSaveResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaMetricViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IMetaMetricCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.cases.support.MetaIssueAssembler;
import vip.changpeng.nl2sql.cases.support.MetaIssueBundle;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaCommandRepository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaValidateService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.List;

/** 指标维护用例：归属校验 → 写行 → 重载快照 → 跑自检 → 有 ERROR 就回滚。 */
@Service
public class MetaMetricCaseImpl implements IMetaMetricCase {

    private static final Logger log = LoggerFactory.getLogger(MetaMetricCaseImpl.class);

    private static final String HINT_ARCHIVED = "已归档的指标不能编辑；如需恢复请先在库里取消归档";

    private final DatasetGuard datasetGuard;

    private final IMetaRepository metaRepository;

    private final IMetaCommandRepository commandRepository;

    private final IMetaValidateService validateService;

    private final TransactionTemplate transactionTemplate;

    public MetaMetricCaseImpl(DatasetGuard datasetGuard,
                              IMetaRepository metaRepository,
                              IMetaCommandRepository commandRepository,
                              IMetaValidateService validateService,
                              PlatformTransactionManager transactionManager) {
        this.datasetGuard = datasetGuard;
        this.metaRepository = metaRepository;
        this.commandRepository = commandRepository;
        this.validateService = validateService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public MetaMetricSaveResultDTO create(String datasetCode, Long actingTenantId, MetaMetricSaveDTO dto) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String code = StringUtils.trimToNull(dto.getCode());
        if (code == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "新增指标必须给出编码 code", "编码会进 IR 与缓存计划，创建后不可更改");
        }

        MetaMetricEntity metric = toEntity(dto, code);
        Long tenantId = dataset.getTenantId();

        MetaMetricSaveResultDTO result = transactionTemplate.execute(status -> {
            try {
                commandRepository.insertMetric(datasetCode, tenantId, metric);
            } catch (DuplicateKeyException e) {
                // 不在写之前查重：查重与写入之间的空隙，正好是两个人同时建同一编码的窗口
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "指标编码已存在：" + code, "换一个编码，或改为更新已有指标");
            }
            return validateOrReject(datasetCode, tenantId, code, status);
        });

        log.info("指标新增: dataset={} code={} saved={} tenant={}",
                datasetCode, code, requireResult(result).isSaved(), tenantId);
        return requireResult(result);
    }

    @Override
    public MetaMetricSaveResultDTO update(String datasetCode, Long actingTenantId,
                                          String code, MetaMetricSaveDTO dto) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String target = requireCode(code);
        if (StringUtils.isNotBlank(dto.getCode()) && !target.equals(dto.getCode().trim())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "路径里的编码与请求体不一致", "更新时以路径编码为准，body 里不要改 code");
        }

        MetaMetricEntity metric = toEntity(dto, target);
        Long tenantId = dataset.getTenantId();

        MetaMetricSaveResultDTO result = transactionTemplate.execute(status -> {
            int rows = commandRepository.updateMetric(datasetCode, tenantId, metric);
            if (rows == 0) {
                throw notFound(target);
            }
            return validateOrReject(datasetCode, tenantId, target, status);
        });

        log.info("指标更新: dataset={} code={} saved={} tenant={}",
                datasetCode, target, requireResult(result).isSaved(), tenantId);
        return requireResult(result);
    }

    @Override
    public void archive(String datasetCode, Long actingTenantId, String code) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String target = requireCode(code);
        Long tenantId = dataset.getTenantId();

        transactionTemplate.executeWithoutResult(status -> {
            int rows = commandRepository.archiveMetric(datasetCode, tenantId, target);
            if (rows == 0) {
                throw notFound(target);
            }
        });
        log.info("指标归档: dataset={} code={} tenant={}", datasetCode, target, tenantId);
    }

    @Override
    public List<MetaMetricViewDTO> list(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        return metaRepository.load(datasetCode, dataset.getTenantId()).getMetrics().stream()
                .map(this::toView)
                .toList();
    }

    // 写后自检

    /** 重载快照跑自检：有 ERROR 就把事务标成 rollback-only 并返回 saved=false。 */
    private MetaMetricSaveResultDTO validateOrReject(String datasetCode, Long tenantId,
                                                     String code, TransactionStatus status) {
        SemanticModelAggregate snapshot = metaRepository.load(datasetCode, tenantId);
        MetaValidateResultVO result = validateService.validate(snapshot);
        // 只回本次改动相关的问题：ERROR 全量（拒绝的理由可能来自别的对象）， WARN 只留本指标的。
        MetaIssueBundle bundle = MetaIssueAssembler.toOwnBundle(result, "metric:" + code);

        if (result.hasError()) {
            status.setRollbackOnly();
            log.info("指标保存被自检拦下: dataset={} code={} error={} warn={}",
                    datasetCode, code, result.errorCount(), result.warnCount());
            return MetaMetricSaveResultDTO.rejected(code, bundle.getIssues(), bundle.getOtherWarnCount());
        }
        return MetaMetricSaveResultDTO.saved(code, bundle.getIssues(), bundle.getOtherWarnCount());
    }

    private String requireCode(String code) {
        String normalized = StringUtils.trimToNull(code);
        if (normalized == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少指标编码 code");
        }
        return normalized;
    }

    private AppException notFound(String code) {
        return new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                "指标不存在或已归档：" + code, HINT_ARCHIVED);
    }

    // 实体映射

    /** DTO → 实体。 */
    private MetaMetricEntity toEntity(MetaMetricSaveDTO dto, String code) {
        String bizName = StringUtils.trimToNull(dto.getBizName());
        if (bizName == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "指标业务名不能为空", "业务名是用户提问时唯一能指代这个指标的东西");
        }
        return MetaMetricEntity.builder()
                .code(code)
                .bizName(bizName)
                .expr(StringUtils.trimToEmpty(dto.getExpr()))
                .requires(dto.getRequires() == null ? List.of() : dto.getRequires())
                .aliases(dto.getAliases() == null ? List.of() : dto.getAliases())
                .caliber(MetricCaliberVO.of(dto.getCaliberDesc(), dto.getBaseFilter()))
                .unit(StringUtils.trimToNull(dto.getUnit()))
                .description(StringUtils.trimToNull(dto.getDescription()))
                .defaultTimeCol(StringUtils.trimToNull(dto.getDefaultTimeCol()))
                .priority(dto.getPriority() == null ? 0 : dto.getPriority())
                .reviewStatus(dto.getReviewed() == null
                        ? null : ReviewStatusEnumVO.fromReviewed(dto.getReviewed()))
                .build();
    }

    private MetaMetricViewDTO toView(MetaMetricEntity metric) {
        MetricCaliberVO caliber = metric.getCaliber() == null
                ? MetricCaliberVO.empty() : metric.getCaliber();
        ReviewStatusEnumVO reviewStatus = metric.getReviewStatus();
        return MetaMetricViewDTO.builder()
                .code(metric.getCode())
                .bizName(metric.getBizName())
                .expr(metric.getExpr())
                .requires(metric.getRequires())
                .aliases(metric.getAliases())
                .caliberDesc(caliber.getCaliberDesc())
                .baseFilter(caliber.getBaseFilter())
                .unit(metric.getUnit())
                .description(metric.getDescription())
                .defaultTimeCol(metric.getDefaultTimeCol())
                .priority(metric.priorityOrZero())
                .reviewed(reviewStatus == null || reviewStatus.isConfirmed())
                .build();
    }

    /** 事务回调一定返回非 null，但 TransactionTemplate#execute 的签名允许 null。 */
    private MetaMetricSaveResultDTO requireResult(MetaMetricSaveResultDTO result) {
        if (result == null) {
            throw new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(), "保存流程没有返回结果");
        }
        return result;
    }
}
