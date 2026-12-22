package vip.changpeng.nl2sql.domain.datasource.adapter.port;

import java.util.List;

/** 从物理业务库读取表结构（introspect）。 */
public interface ISchemaIntrospectPort {

    /** 读一个库的表与列。 */
    List<IntrospectedTable> introspect(vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity datasource,
                                       String schema, boolean withSamples);

    /** 一张表的结构。 */
    @lombok.Getter
    @lombok.Builder
    class IntrospectedTable {

        /** 表名。 */
        private final String name;

        /** 表注释（PG 的 COMMENT ON TABLE / MySQL 的 table_comment） */
        private final String comment;

        private final List<IntrospectedColumn> columns;
    }

    @lombok.Getter
    @lombok.Builder
    class IntrospectedColumn {

        private final String name;

        /** 原始类型串，如 varchar(64) / numeric(12,2) */
        private final String dataType;

        /** 是否可空 */
        private final boolean nullable;

        /** 列注释 */
        private final String comment;

        /** 是否是主键列。 */
        private final boolean primaryKey;

        /** 样例值（只有 withSamples=true 时非空） */
        private final List<String> sampleValues;
    }
}
