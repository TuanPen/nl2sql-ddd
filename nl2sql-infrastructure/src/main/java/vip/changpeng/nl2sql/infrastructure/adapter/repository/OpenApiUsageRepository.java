package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenApiUsageRepository;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiUsageVO;
import vip.changpeng.nl2sql.infrastructure.dao.IOpenApiUsageDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenApiUsagePO;

/** 用量读端口的实现。 */
@Repository
public class OpenApiUsageRepository implements IOpenApiUsageRepository {

    private final IOpenApiUsageDao dao;

    public OpenApiUsageRepository(IOpenApiUsageDao dao) {
        this.dao = dao;
    }

    @Override
    public OpenApiUsageVO usage(long appId, int days) {
        OpenApiUsagePO row = dao.usage(appId, days);
        return OpenApiUsageVO.builder()
                .appId(appId)
                .days(days)
                .total(row.getTotal())
                .ok(row.getOk())
                .refused(row.getRefused())
                .failed(row.getFailed())
                .empty(row.getEmpty())
                .clarify(row.getClarify())
                .cacheHits(row.getCacheHits())
                .avgElapsedMs(row.getAvgElapsedMs())
                .promptTokens(row.getPromptTokens())
                .completionTokens(row.getCompletionTokens())
                .cachedTokens(row.getCachedTokens())
                .firstAt(row.getFirstAt())
                .lastAt(row.getLastAt())
                .build();
    }
}
