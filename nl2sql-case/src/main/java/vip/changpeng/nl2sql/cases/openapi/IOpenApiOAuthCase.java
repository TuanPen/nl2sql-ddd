package vip.changpeng.nl2sql.cases.openapi;

import vip.changpeng.nl2sql.api.dto.openapi.OpenApiTokenAckDTO;

/** 开放平台的换令牌与吊销。 */
public interface IOpenApiOAuthCase {

    /** 用客户端凭证换一张访问令牌。 */
    OpenApiTokenAckDTO issue(String clientId, String clientSecret, String remoteAddr);

    /** 吊销一张令牌。 */
    void revoke(String token, String clientId, String clientSecret);
}
