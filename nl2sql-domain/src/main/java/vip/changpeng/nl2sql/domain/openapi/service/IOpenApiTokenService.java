package vip.changpeng.nl2sql.domain.openapi.service;

import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiIssuedTokenVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiTokenStateVO;

import java.util.Optional;

/** 开放平台令牌：签发、校验、吊销。 */
public interface IOpenApiTokenService {

    /** 签发一张新令牌。 */
    OpenApiIssuedTokenVO issue(OpenAppEntity app);

    /** 校验令牌，通过则顺便滑动续期。 */
    Optional<OpenApiTokenStateVO> verify(String raw);

    /** 吊销单张令牌（RFC 7009）。 */
    void revoke(String raw);

    /** 让某个应用的全部在途令牌立即失效。 */
    int revokeAll(long appId);

    /** 闲置剩余秒数（Redis TTL）。 */
    long idleLeftSeconds(String raw);

    /** 绝对剩余秒数 */
    long absoluteLeftSeconds(OpenApiTokenStateVO state);
}
