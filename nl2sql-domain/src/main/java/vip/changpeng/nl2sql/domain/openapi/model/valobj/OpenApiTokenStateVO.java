package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.Set;

/** 令牌在服务端留存的状态。 */
@Getter
@Builder
public class OpenApiTokenStateVO {

    private final long appId;

    private final long tenantId;

    private final String datasetCode;

    private final Set<String> scopes;

    /** 签发时刻（毫秒）。 */
    private final long issuedAt;

    /** 绝对过期时刻（毫秒）。 */
    private final long absoluteExpiresAt;

    /** sliding = 用着就续；manual = 到点必换 */
    private final String renewMode;

    /** 闲置有效期（秒），续期时用它把 TTL 推回满值 */
    private final int idleTtl;

    public boolean absoluteExpired(long nowMillis) {
        return nowMillis >= absoluteExpiresAt;
    }
}
