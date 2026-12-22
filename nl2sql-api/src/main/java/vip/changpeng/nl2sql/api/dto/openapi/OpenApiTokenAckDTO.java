package vip.changpeng.nl2sql.api.dto.openapi;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

/** 换令牌的成功响应（RFC 6749 §5.1）。 */
@Data
@Builder
public class OpenApiTokenAckDTO {

    @JsonProperty("access_token")
    private String accessToken;

    /** 固定 Bearer。 */
    @JsonProperty("token_type")
    private String tokenType;

    /** 还能用多少秒 */
    @JsonProperty("expires_in")
    private long expiresIn;

    /** 空格分隔的授权范围，与文档表格同序 */
    @JsonProperty("scope")
    private String scope;
}
