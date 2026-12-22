package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;
import java.util.List;

/** 一条问答日志的管理台视图（反馈归属校验与问题队列共用）。 */
@Getter
@Builder
public class QueryLogBriefVO {

    private final Long id;

    private final String datasetCode;

    private final Long tenantId;

    private final String question;

    private final String outcome;

    /** 失败或拒答发生的阶段；OK 时为空 */
    private final String stage;

    private final String error;

    private final String metric;

    private final OffsetDateTime createdAt;

    private final TriageStatusEnumVO triageStatus;

    private final String triageNote;

    private final String fixRef;

    /** 挂在日志上的判断编码，如 ["WRONG_CALIBER","TOO_SLOW"]；没有反馈时为空列表 */
    private final List<String> verdicts;
}
