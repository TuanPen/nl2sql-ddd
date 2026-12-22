package vip.changpeng.nl2sql.domain.ask.adapter.port;

import java.util.Optional;

/** 预览计划的暂存（planId）。 */
public interface IPlanStorePort {

    /** 暂存有效期：5 分钟。 */
    long TTL_SECONDS = 300;

    /** 存一份计划。 */
    String save(StoredPlan plan);

    /** 取回。 */
    Optional<StoredPlan> load(String planId, Long actingTenantId);

    /** 暂存内容。 */
    @lombok.Getter
    @lombok.Builder
    class StoredPlan {

        /** 归属租户。 */
        private final Long tenantId;

        /** 数据源 id（execute 时重新取实体，避免存快照后数据源被改） */
        private final Long datasourceId;

        /** 已编译的 SQL。 */
        private final String sql;

        /** 绑定参数（编译产物，不是用户输入）。 */
        private final java.util.Map<String, Object> params;

        /** 结果列别名（SELECT 顺序）。 */
        private final java.util.List<String> selectColumns;

        /** 数据集编码，用于结果打码与日志 */
        private final String datasetCode;

        /** 编译这份 SQL 用的 IR。 */
        private final vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO ir;

        /** 原问句，只用于日志与结果文案 */
        private final String question;

        /** 采集时间（毫秒时间戳），用于"计划已生成 N 秒"的提示 */
        private final long createdAt;

        /** 产出这份 SQL 的通道（ir / freeform）。 */
        private final String channel;

        /** 通道 B 的"别名 → 中文表头"。 */
        private final java.util.Map<String, String> labels;

        /** 通道 B 声明的维度列，决定确认后的图表形态；通道 A 为 null */
        private final java.util.List<String> dimensions;

        /** 通道 B 替用户做的假设。 */
        private final java.util.List<String> assumptions;

        /** 用户自己确认过的口径（澄清答过的、改写过的假设）。 */
        private final java.util.List<String> confirmed;

        /** 通道 B 的取数思路；通道 A 为 null */
        private final String reasoning;
    }
}
