package vip.changpeng.nl2sql.trigger.http.openapi;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiPingDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiProfileDTO;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

/** 开放平台的连通性与身份回显。 */
@RestController
@RequestMapping("/openapi/v1")
public class OpenApiMetaController {

    /** 最便宜的端点：不查库、不调模型。 */
    @RequireScope(OpenApiScopeEnumVO.NONE)
    @GetMapping("/ping")
    public OpenApiPingDTO ping() {
        OpenApiPrincipalVO p = principal();
        return OpenApiPingDTO.builder()
                .status("ok")
                .appName(p.getAppName())
                .tenantId(p.getTenantId())
                .datasetCode(p.getDatasetCode())
                // 令牌过期判断依赖时钟，服务端时间让对接方有个校准依据
                .serverTime(System.currentTimeMillis())
                .build();
    }

    /** 应用自己的身份与浮窗文案。 */
    @RequireScope(OpenApiScopeEnumVO.NONE)
    @GetMapping("/profile")
    public OpenApiProfileDTO profile() {
        OpenApiPrincipalVO p = principal();
        return OpenApiProfileDTO.builder()
                .appName(p.getAppName())
                .clientId(p.getClientId())
                .tenantId(p.getTenantId())
                .datasetCode(p.getDatasetCode())
                .scope(OpenApiScopeEnumVO.join(p.getScopes()))
                // 文案已在过滤器里兜过底（OpenAppEntity#effectiveUi*），前端不必再判空
                .uiTitle(p.getUiTitle())
                .uiWelcome(p.getUiWelcome())
                .uiPlaceholder(p.getUiPlaceholder())
                .build();
    }

    /** 防御性判空：正常链路上过滤器已验过令牌并写入上下文。 */
    private OpenApiPrincipalVO principal() {
        OpenApiPrincipalVO p = OpenApiContext.get();
        if (p == null) {
            throw OpenApiException.unauthorized("缺少有效的 access_token",
                    "请在 Authorization 头带上 Bearer 令牌；若已带上仍失败，请联系平台（带 X-Request-Id）");
        }
        return p;
    }
}
