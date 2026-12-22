package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/** 待处置列表的一行：一条被质疑的问答，或一条系统失败的问答。 */
@Data
@Builder
public class TriageQueueItemDTO {

    /** 就是问答响应里下发过的 queryLogId */
    private Long id;

    private String datasetCode;

    private String question;

    /** OK / EMPTY / REFUSED / FAILED */
    private String outcome;

    /** 失败或拒答发生的阶段；OK 时为空 */
    private String stage;

    private String error;

    private String metric;

    private OffsetDateTime createdAt;

    /** NEW / ACKED / FIXED / IGNORED */
    private String triageStatus;

    private String triageNote;

    private String fixRef;

    /** 挂在这条日志上的判断编码，如 ["WRONG_CALIBER"]；用于在列表上打标签 */
    private List<String> verdicts;
}
