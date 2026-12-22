package vip.changpeng.nl2sql.api.dto.openapi;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

/** OAuth 端点的失败响应（RFC 6749 §5.2）。 */
@Data
@Builder
public class OpenApiOAuthErrorDTO {

    /** RFC 词表：invalid_request / invalid_client / temporarily_unavailable */
    @JsonProperty("error")
    private String error;

    /** 人能读的说明。 */
    @JsonProperty("error_description")
    private String errorDescription;
}
