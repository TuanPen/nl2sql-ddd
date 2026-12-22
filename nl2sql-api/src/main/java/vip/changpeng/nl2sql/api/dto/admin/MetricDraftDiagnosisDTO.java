package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 指标草稿的挖掘诊断。 */
@Data
@Builder
public class MetricDraftDiagnosisDTO {

    private int windowDays;

    /** 扫到的日志行数 */
    private int scannedLogs;

    /** 其中解析出聚合表达式的条数 */
    private int aggregatedSqls;

    /** 归一化去重后的候选组数 */
    private int candidateGroups;

    /** 次数不够、被门槛挡掉的组数 */
    private int belowThreshold;

    /** 因"已有同表达式指标"跳过的组数 */
    private int alreadyExists;

    /** 最终输出条数，与列表接口的长度一致 */
    private int kept;

    /** 一句话结论：断在哪一步 */
    private String conclusion;

    /** 下一步建议：该干什么 */
    private String nextAction;
}
