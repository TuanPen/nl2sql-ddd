package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

/** 挖掘诊断：把"为什么没有草稿"变成一组可定位的计数。 */
@Data
@Builder
public class MetricDraftDiagnosisVO {

    /** 统计窗口（天） */
    private int windowDays;

    /** 扫到的日志行数（池子有多大） */
    private int scannedLogs;

    /** 其中解析出至少一个聚合表达式的条数（池子里有多少能挖） */
    private int aggregatedSqls;

    /** 归一化去重后的候选组数 */
    private int candidateGroups;

    /** 未达门槛的组数：有候选，但次数不够 */
    private int belowThreshold;

    /** 因"已有同表达式指标"跳过的组数 */
    private int alreadyExists;

    /** 最终输出的草稿数，等于 drafts.size() */
    private int kept;

    /** 一句话结论：断在哪一步，用的是人话不是枚举 */
    private String conclusion;

    /** 下一步建议。 */
    private String nextAction;
}
