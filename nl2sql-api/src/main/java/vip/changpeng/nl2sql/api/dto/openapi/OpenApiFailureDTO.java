package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Builder;
import lombok.Data;

/** 开放平台的失败响应： error + hint + stage 三段，与内部失败同形。 */
@Data
@Builder
public class OpenApiFailureDTO {

    private String error;

    private String hint;

    private String stage;
}
