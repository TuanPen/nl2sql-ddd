package vip.changpeng.nl2sql.cases.openapi.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiUsageCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenApiUsageRepository;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiUsageVO;

/** 用量用例实现：解析窗口 → 读端口 → 算比率。 */
@Service
public class OpenApiUsageCaseImpl implements IOpenApiUsageCase {

    private static final int DEFAULT_DAYS = 30;

    private static final int MAX_DAYS = 90;

    private final IOpenApiUsageRepository usageRepository;

    public OpenApiUsageCaseImpl(IOpenApiUsageRepository usageRepository) {
        this.usageRepository = usageRepository;
    }

    @Override
    public OpenApiUsageDTO usage(long appId, String rawDays) {
        int days = days(rawDays);
        OpenApiUsageVO vo = usageRepository.usage(appId, days);
        // total = 0 时给 0 而不是 NaN：JSON 里的 NaN 不是合法数值， 严格的客户端解析器会直接抛异常，把一份"没有调用"的报表变成一次故障
        double rate = vo.getTotal() == 0 ? 0d : (double) vo.getCacheHits() / vo.getTotal();
        return OpenApiUsageDTO.builder()
                .appId(vo.getAppId())
                .days(vo.getDays())
                .total(vo.getTotal())
                .ok(vo.getOk())
                .refused(vo.getRefused())
                .failed(vo.getFailed())
                .empty(vo.getEmpty())
                .clarify(vo.getClarify())
                .cacheHits(vo.getCacheHits())
                .cacheHitRate(rate)
                .avgElapsedMs(vo.getAvgElapsedMs())
                .promptTokens(vo.getPromptTokens())
                .completionTokens(vo.getCompletionTokens())
                .cachedTokens(vo.getCachedTokens())
                .firstAt(vo.getFirstAt())
                .lastAt(vo.getLastAt())
                .build();
    }

    private int days(String raw) {
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_DAYS;
        }
        int parsed;
        try {
            parsed = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw OpenApiException.invalidRequest("days 必须是整数：" + raw,
                    "例如 ?days=30；不传默认 30 天，上限 " + MAX_DAYS + " 天");
        }
        if (parsed < 1 || parsed > MAX_DAYS) {
            throw OpenApiException.invalidRequest("days 超出范围：" + parsed,
                    "可取 1 ~ " + MAX_DAYS + "；不传默认 " + DEFAULT_DAYS + " 天");
        }
        return parsed;
    }
}
