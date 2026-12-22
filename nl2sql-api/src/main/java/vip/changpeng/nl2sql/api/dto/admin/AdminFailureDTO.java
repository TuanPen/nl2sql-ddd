package vip.changpeng.nl2sql.api.dto.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/** 管理台失败响应体：{@code {error, hint, stage}} + 真实 HTTP 状态码。 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AdminFailureDTO {

    /** 发生了什么，面向操作者 */
    private String error;

    /** 可以怎么做；没有建议时省略这个键 */
    private String hint;

    /** 失败阶段，取值见 MetaErrorStageEnumVO */
    private String stage;
}
