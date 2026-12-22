package vip.changpeng.nl2sql.api.dto.ask;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/** 失败响应体：{@code {error, hint, stage}} + 真实 HTTP 状态码。 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AskFailureDTO {

    /** 发生了什么，面向终端用户 */
    private String error;

    /** 可以怎么做；没有建议时省略这个键 */
    private String hint;

    /** 失败阶段，取值见 AskErrorStageEnumVO */
    private String stage;
}
