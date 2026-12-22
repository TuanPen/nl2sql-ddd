package vip.changpeng.nl2sql.trigger.http.openapi;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiUsageCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

/** 用量统计。 */
@RestController
@RequestMapping("/openapi/v1")
public class OpenApiStatsController {

    private final IOpenApiUsageCase usageCase;

    public OpenApiStatsController(IOpenApiUsageCase usageCase) {
        this.usageCase = usageCase;
    }

    @RequireScope(OpenApiScopeEnumVO.STATS_READ)
    @GetMapping("/stats/usage")
    public OpenApiUsageDTO usage(@RequestParam(value = "days", required = false) String days) {
        OpenApiPrincipalVO principal = OpenApiContext.get();
        if (principal == null) {
            throw OpenApiException.unauthorized("缺少有效的 access_token",
                    "请在 Authorization 头带上 Bearer 令牌；若已带上仍失败，请联系平台（带 X-Request-Id）");
        }
        return usageCase.usage(principal.getAppId(), days);
    }
}
