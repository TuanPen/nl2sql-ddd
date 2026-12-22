package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 刚签发的一张令牌。 */
@Getter
@Builder
public class OpenApiIssuedTokenVO {

    /** 形如 oat_xxx。 */
    private final String raw;

    /** SHA-256 摘要，作为 Redis key 与审计字段 */
    private final String tokenHash;

    private final OpenApiTokenStateVO state;

    /** 剩余有效期（秒）= 闲置剩余与绝对剩余的较小值。 */
    public long expiresInSeconds(long nowMillis) {
        long idle = state.getIdleTtl();
        long absoluteLeft = (state.getAbsoluteExpiresAt() - nowMillis) / 1000;
        return Math.max(0, Math.min(idle, absoluteLeft));
    }
}
