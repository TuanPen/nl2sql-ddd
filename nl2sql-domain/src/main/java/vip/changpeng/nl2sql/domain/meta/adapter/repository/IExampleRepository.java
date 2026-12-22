package vip.changpeng.nl2sql.domain.meta.adapter.repository;

import java.util.List;

/** 示例库（example 表）的读写。 */
public interface IExampleRepository {

    /** 列出某个数据集的示例。 */
    List<ExampleEntity> list(String datasetCode, Long tenantId, String kind);

    /** 新增，返回新行 id */
    long insert(String datasetCode, Long tenantId, ExampleEntity example);

    /** 删除一条。 */
    int delete(long id, String datasetCode, Long tenantId);

    /** 示例实体。 */
    @lombok.Getter
    @lombok.Builder
    class ExampleEntity {

        private final Long id;

        private final String datasetCode;

        /** seed（人工登记）/ promoted（日志采纳） */
        private final String kind;

        private final String question;

        /** 关联的指标编码，可为空 */
        private final String metric;

        private final List<String> tags;

        /** IR 的 JSON 文本（通道 A 的示例） */
        private final String ir;

        /** SQL 文本（通道 B 的示例）。 */
        private final String sqlText;

        private final String source;

        private final Long sourceLogId;

        private final Boolean enabled;

        private final Integer ord;

        private final Long revision;
    }
}
