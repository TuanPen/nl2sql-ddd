package vip.changpeng.nl2sql.api.dto.admin;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 语义层快照（{@code GET|PUT /api/admin/datasets/{code}/meta} 的载体）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaSnapshotDTO {

    @Builder.Default
    private List<Table> tables = new ArrayList<>();

    @Builder.Default
    private List<Metric> metrics = new ArrayList<>();

    @Builder.Default
    private List<Relation> relations = new ArrayList<>();

    /** 表 + 其列。 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Table {

        private String name;
        private String bizName;
        private String description;
        @Builder.Default
        private List<String> aliases = new ArrayList<>();
        private Integer ord;
        /** 粒度：一行代表什么。 */
        private String grain;
        private Boolean queryable;
        private Boolean sensitive;
        /** PENDING / CONFIRMED */
        private String reviewStatus;
        @Builder.Default
        private List<Column> columns = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Column {

        private String tableName;
        private String name;
        private String bizName;
        /** NUMBER / MONEY / DIM / ENUM / DATETIME */
        private String dataType;
        /** ID / FK / MEASURE / DIM / ENUM / TIME */
        private String role;
        private String description;
        @Builder.Default
        private List<String> aliases = new ArrayList<>();
        /** 枚举字典：值 → 含义。 */
        private Map<String, String> options;
        private Integer ord;
        private Boolean queryable;
        private String unit;
        private Boolean nullable;
        /** 样例值。 */
        private List<String> sampleValues;
        private Boolean sensitive;
        private String reviewStatus;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Metric {

        private String code;
        private String bizName;
        private String expr;
        @Builder.Default
        private List<String> requires = new ArrayList<>();
        /** 口径（人话）。 */
        private String caliberDesc;
        /** 基础过滤（后缀 WHERE）。 */
        private String baseFilter;
        private String unit;
        private String description;
        @Builder.Default
        private List<String> aliases = new ArrayList<>();
        private String defaultTimeCol;
        private Integer priority;
        private String reviewStatus;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Relation {

        private String leftTable;
        private String leftColumn;
        private String rightTable;
        private String rightColumn;
        /** 基数。 */
        private String type;
        private String description;
        private String reviewStatus;
    }
}
