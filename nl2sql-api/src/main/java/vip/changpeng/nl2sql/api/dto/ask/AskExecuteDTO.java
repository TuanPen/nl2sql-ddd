package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Data;

/** 执行已确认计划的请求体（POST /api/ask/execute）。 */
@Data
public class AskExecuteDTO {

    /** 预览时下发的句柄。 */
    private String planId;

    /** 确认卡上的选中项；无歧义时留空 */
    private String optionId;
}
