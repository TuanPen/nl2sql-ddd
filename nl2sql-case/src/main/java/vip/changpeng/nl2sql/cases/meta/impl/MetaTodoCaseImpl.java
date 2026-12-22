package vip.changpeng.nl2sql.cases.meta.impl;

import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaSummaryDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaTodoItemDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaTodoViewDTO;
import vip.changpeng.nl2sql.cases.meta.IMetaTodoCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaSummaryVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoItemVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoViewVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaTodoService;

import java.util.List;

/** 体检用例：判归属 → 加载快照 → 问一句"索引落后吗" → 交给领域服务算待办。 */
@Service
public class MetaTodoCaseImpl implements IMetaTodoCase {

    private final DatasetGuard datasetGuard;

    private final IMetaRepository metaRepository;

    private final IMetaTodoService metaTodoService;

    public MetaTodoCaseImpl(DatasetGuard datasetGuard, IMetaRepository metaRepository,
                            IMetaTodoService metaTodoService) {
        this.datasetGuard = datasetGuard;
        this.metaRepository = metaRepository;
        this.metaTodoService = metaTodoService;
    }

    @Override
    public MetaTodoViewDTO todos(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        Long tenantId = dataset.getTenantId();
        SemanticModelAggregate model = metaRepository.load(datasetCode, tenantId);
        boolean stale = metaRepository.indexStale(datasetCode, tenantId);

        MetaTodoViewVO view = metaTodoService.build(model, stale);
        return MetaTodoViewDTO.builder()
                .dataset(view.getDataset())
                .blockers(view.getBlockers().stream().map(this::toItem).toList())
                .items(view.getItems().stream().map(this::toItem).toList())
                .summary(toSummary(view.getSummary()))
                .indexStale(view.isIndexStale())
                .build();
    }

    private MetaTodoItemDTO toItem(MetaTodoItemVO vo) {
        return MetaTodoItemDTO.builder()
                .key(vo.getKey())
                .label(vo.getLabel())
                .detail(vo.getDetail())
                .count(vo.getCount())
                .keys(vo.getKeys() == null ? List.of() : vo.getKeys())
                .filter(vo.getFilter())
                .blocker(vo.isBlocker())
                .build();
    }

    private MetaSummaryDTO toSummary(MetaSummaryVO vo) {
        if (vo == null) {
            return MetaSummaryDTO.builder().build();
        }
        return MetaSummaryDTO.builder()
                .tables(vo.getTables())
                .columns(vo.getColumns())
                .businessColumns(vo.getBusinessColumns())
                .relations(vo.getRelations())
                .metrics(vo.getMetrics())
                .metricsWithoutFilter(vo.getMetricsWithoutFilter())
                .columnsMissingBizName(vo.getColumnsMissingBizName())
                .enumWithoutDict(vo.getEnumWithoutDict())
                .pendingReview(vo.getPendingReview())
                .notQueryable(vo.getNotQueryable())
                .build();
    }
}
