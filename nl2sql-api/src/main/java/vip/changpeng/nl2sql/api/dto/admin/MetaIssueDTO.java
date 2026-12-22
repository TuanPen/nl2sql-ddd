package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 一条自检问题（管理台展示用）。 */
@Data
@Builder
public class MetaIssueDTO {

    /** error 阻塞保存，warn 放行并提示 */
    private String severity;

    /** 问题定位，如 metric:order_amount */
    private String target;

    /** 给维护者看的说明，指明怎么改 */
    private String message;
}
