package vip.changpeng.nl2sql.cases.dataset.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.CacheStatusQuestionDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetCacheStatusDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetReindexDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetValidateDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.dataset.IDatasetOpsCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.cases.support.MetaIssueAssembler;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCacheAdminPort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheStatsVO;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IDatasetDataRangePort;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaValidateService;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IIndexRebuildLockPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.SchemaIndexResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.ISchemaIndexService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.Optional;

/** 数据集运维：自检与索引重建。 */
@Service
public class DatasetOpsCaseImpl implements IDatasetOpsCase {

    private static final Logger log = LoggerFactory.getLogger(DatasetOpsCaseImpl.class);

    private final DatasetGuard datasetGuard;

    private final IMetaRepository metaRepository;

    private final IMetaValidateService validateService;

    private final ISchemaIndexService indexService;

    private final ISchemaChunkRepository chunkRepository;

    private final IIndexRebuildLockPort rebuildLockPort;

    private final IPlanCacheAdminPort planCacheAdminPort;

    /** 数据时间范围：重建索引时顺便算一次，供 prompt 判断"今天是哪天" */
    private final IDatasetDataRangePort dataRangePort;

    /** 作废问句最多回几条。 */
    private static final int STALE_QUESTION_LIMIT = 5;

    public DatasetOpsCaseImpl(DatasetGuard datasetGuard,
                              IMetaRepository metaRepository,
                              IMetaValidateService validateService,
                              ISchemaIndexService indexService,
                              ISchemaChunkRepository chunkRepository,
                              IIndexRebuildLockPort rebuildLockPort,
                              IPlanCacheAdminPort planCacheAdminPort,
                              IDatasetDataRangePort dataRangePort) {
        this.datasetGuard = datasetGuard;
        this.metaRepository = metaRepository;
        this.validateService = validateService;
        this.indexService = indexService;
        this.chunkRepository = chunkRepository;
        this.rebuildLockPort = rebuildLockPort;
        this.planCacheAdminPort = planCacheAdminPort;
        this.dataRangePort = dataRangePort;
    }

    @Override
    public DatasetValidateDTO validate(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaValidateResultVO result = validateService.validate(
                metaRepository.load(dataset.getCode(), dataset.getTenantId()));
        return DatasetValidateDTO.builder()
                .datasetCode(dataset.getCode())
                .clean(result.isClean())
                .errorCount((int) result.errorCount())
                .warnCount((int) result.warnCount())
                .issues(MetaIssueAssembler.toDtoList(result))
                .build();
    }

    @Override
    public DatasetReindexDTO reindex(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String code = dataset.getCode();
        Long tenantId = dataset.getTenantId();

        Optional<IIndexRebuildLockPort.Handle> acquired = rebuildLockPort.tryAcquire(code);
        if (acquired.isEmpty()) {
            // 不排队等：向量化可能几十秒，请求线程挂在那里比直接告诉"稍后再试"更糟
            throw new AppException(MetaErrorStageEnumVO.BUSY.getCode(),
                    "该数据集正在重建索引：" + code,
                    "等上一次重建结束再试；并发重建会让后一次覆盖前一次的块");
        }

        long startedAt = System.currentTimeMillis();
        IIndexRebuildLockPort.Handle handle = acquired.get();
        try (handle) {
            // 取锁之后才加载快照：锁之前加载的那份，可能在等锁期间就过期了
            SemanticModelAggregate snapshot = metaRepository.load(code, tenantId);
            MetaValidateResultVO check = validateService.validate(snapshot);
            if (check.hasError()) {
                return rejected(dataset, check, startedAt);
            }
            SchemaIndexResultVO built = indexService.rebuild(snapshot, tenantId);
            // 顺带算出业务数据的真实时间范围（这次本来就连着业务库，成本可忽略）。
            refreshDataRange(code, tenantId, snapshot);
            long took = System.currentTimeMillis() - startedAt;
            log.info("索引重建: dataset={} chunks={} mode={} took={}ms warn={}",
                    code, built.getChunkCount(), built.getIndexVersion(), took, check.warnCount());
            return DatasetReindexDTO.builder()
                    .datasetCode(code)
                    .indexed(true)
                    .chunkCount(built.getChunkCount())
                    .indexVersion(built.getIndexVersion())
                    .dimension(built.getDimension())
                    .tookMillis(took)
                    .warnCount((int) check.warnCount())
                    .issues(MetaIssueAssembler.toDtoList(check))
                    .note(built.getNote())
                    .build();
        }
    }

    /** 收集各指标的默认时间列，交给端口去求 MIN/MAX。 */
    private void refreshDataRange(String datasetCode, Long tenantId,
                                  SemanticModelAggregate snapshot) {
        try {
            java.util.LinkedHashSet<String> cols = new java.util.LinkedHashSet<>();
            if (snapshot.getMetrics() != null) {
                for (MetaMetricEntity metric : snapshot.getMetrics()) {
                    if (!metric.hasDefaultTimeColumn()) {
                        continue;
                    }
                    String tc = metric.getDefaultTimeCol();
                    if (tc.indexOf('.') > 0) {
                        cols.add(tc);
                        continue;
                    }
                    java.util.List<String> requires = metric.getRequires();
                    if (requires == null || requires.isEmpty()) {
                        cols.add(tc);
                        continue;
                    }
                    for (String table : requires) {
                        cols.add(table + "." + tc);
                    }
                }
            }
            dataRangePort.refresh(datasetCode, tenantId, new java.util.ArrayList<>(cols));
        } catch (RuntimeException e) {
            // 算不出范围不该让重建索引失败：索引已经建好了，范围只是锦上添花
            log.warn("计算数据时间范围失败，索引仍然有效: dataset={} err={}",
                    datasetCode, e.getMessage());
        }
    }

    @Override
    public DatasetCacheStatusDTO cacheStatus(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String code = dataset.getCode();
        Long tenantId = dataset.getTenantId();
        // 指纹照常读：读失败说明 meta 那四张表查不动了，那是真故障，该暴露成 500， 而不是回一个 stale=0、看起来"一切正常"的假报表
        String digest = metaRepository.semanticDigest(code, tenantId);
        PlanCacheStatsVO stats = planCacheAdminPort.stats(code, tenantId, digest, STALE_QUESTION_LIMIT);
        return DatasetCacheStatusDTO.builder()
                .datasetCode(code)
                .semanticDigest(stats.getSemanticDigest())
                .total(stats.getTotal())
                .active7d(stats.getActive7d())
                .active30d(stats.getActive30d())
                .stale(stats.getStale())
                .staleQuestions(stats.getStaleQuestions().stream()
                        .map(item -> CacheStatusQuestionDTO.builder()
                                .question(item.getQuestion())
                                .lastUsedAt(item.getLastUsedAt())
                                .build())
                        .toList())
                .build();
    }

    /** 自检没过：不重建，但要把"索引现在是什么样"如实报回去。 */
    private DatasetReindexDTO rejected(DatasetEntity dataset, MetaValidateResultVO check, long startedAt) {
        String code = dataset.getCode();
        int existing = chunkRepository.countByDataset(code);
        log.info("索引重建被自检拦下: dataset={} error={} warn={} 现有块={}",
                code, check.errorCount(), check.warnCount(), existing);
        return DatasetReindexDTO.builder()
                .datasetCode(code)
                .indexed(false)
                .chunkCount(existing)
                .indexVersion(chunkRepository.currentIndexVersion(code))
                .tookMillis(System.currentTimeMillis() - startedAt)
                .warnCount((int) check.warnCount())
                .issues(MetaIssueAssembler.toDtoList(check))
                .note("语义层有 " + check.errorCount() + " 个错误，索引未改动；先修完再重建")
                .build();
    }
}
