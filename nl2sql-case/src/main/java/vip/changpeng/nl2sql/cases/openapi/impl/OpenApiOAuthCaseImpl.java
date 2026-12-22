package vip.changpeng.nl2sql.cases.openapi.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiTokenAckDTO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiOAuthCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ITenantStatePort;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiIssuedTokenVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;

/** 换令牌与吊销。 */
@Slf4j
@Service
public class OpenApiOAuthCaseImpl implements IOpenApiOAuthCase {

    private final IOpenAppRepository apps;

    private final ISecretHashPort secrets;

    private final IOpenApiTokenService tokens;

    private final ITenantStatePort tenants;

    public OpenApiOAuthCaseImpl(IOpenAppRepository apps, ISecretHashPort secrets,
                                IOpenApiTokenService tokens, ITenantStatePort tenants) {
        this.apps = apps;
        this.secrets = secrets;
        this.tokens = tokens;
        this.tenants = tenants;
    }

    @Override
    public OpenApiTokenAckDTO issue(String clientId, String clientSecret, String remoteAddr) {
        OpenAppEntity app = authenticate(clientId, clientSecret, remoteAddr);

        OpenApiIssuedTokenVO issued = tokens.issue(app);
        long expiresIn = issued.expiresInSeconds(System.currentTimeMillis());
        log.info("签发开放平台令牌: app={} clientId={} tenant={} 来源={} 有效期={}s",
                app.getName(), app.getClientId(), app.getTenantId(), remoteAddr, expiresIn);

        return OpenApiTokenAckDTO.builder()
                .accessToken(issued.getRaw())
                .tokenType("Bearer")
                .expiresIn(expiresIn)
                .scope(OpenApiScopeEnumVO.join(app.getScopes()))
                .build();
    }

    @Override
    public void revoke(String token, String clientId, String clientSecret) {
        // 带了凭证就先验：否则任何人都能吊销别人的令牌（拿到泄漏的令牌串即可）。
        if (StringUtils.isNotBlank(clientId)) {
            authenticate(clientId, clientSecret, "revoke");
        }
        tokens.revoke(token);
    }

    /** 客户端凭证校验。 */
    private OpenAppEntity authenticate(String clientId, String clientSecret, String remoteAddr) {
        if (StringUtils.isBlank(clientId) || StringUtils.isBlank(clientSecret)) {
            throw OpenApiException.invalidClient("缺少 client_id 或 client_secret",
                    "在表单里带 grant_type/client_id/client_secret，或用 Authorization: Basic 传凭证");
        }
        OpenAppEntity app = apps.findByClientId(clientId.trim());
        if (app == null || !app.usable()) {
            log.info("换令牌失败（应用不存在或不可用）: clientId={} 来源={}", clientId, remoteAddr);
            throw OpenApiException.invalidClient("客户端凭据无效",
                    "请确认 client_id / client_secret 正确，且应用未被停用或删除");
        }
        if (!secrets.matches(clientSecret, app.getSecretHash())) {
            log.info("换令牌失败（密钥不匹配）: app={} clientId={} 来源={}",
                    app.getName(), clientId, remoteAddr);
            throw OpenApiException.invalidClient("客户端凭据无效",
                    "请确认 client_id / client_secret 正确，且应用未被停用或删除");
        }
        // 租户闸门放在凭证之后：凭证都不对时说"你的租户停了"等于告诉对方"这个 client_id 是真的"
        if (!tenants.active(app.getTenantId())) {
            throw OpenApiException.tenantDisabled("所属租户已停用或已过期",
                    "问答已停止，历史数据仍可查。请联系平台管理员续期");
        }
        return app;
    }
}
