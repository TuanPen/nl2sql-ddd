package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.ISchemaIntrospectPort;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/** 用 JDBC 元数据读表结构。 */
@Slf4j
@Component
public class JdbcSchemaIntrospectAdapter implements ISchemaIntrospectPort {

    /** PG 的系统 schema */
    private static final Set<String> PG_SYSTEM_SCHEMAS = Set.of(
            "pg_catalog", "information_schema", "pg_toast");

    /** MySQL 的系统库 */
    private static final Set<String> MYSQL_SYSTEM_SCHEMAS = Set.of(
            "information_schema", "mysql", "performance_schema", "sys");

    /** 样例值最多取几个。 */
    private static final int SAMPLE_LIMIT = 3;

    /** 单次 introspect 的表数上限。 */
    private static final int MAX_TABLES = 500;

    private final SecretBox secretBox;

    public JdbcSchemaIntrospectAdapter(SecretBox secretBox) {
        this.secretBox = secretBox;
    }

    @Override
    public List<IntrospectedTable> introspect(DatasourceEntity datasource, String schema,
                                              boolean withSamples) {
        if (datasource == null) {
            throw new IllegalArgumentException("数据源不存在");
        }
        String plain;
        try {
            plain = secretBox.decrypt(datasource.getPasswordEnc());
        } catch (RuntimeException e) {
            // 解密失败与"连不上"是两件事：前者要运维检查主密钥，后者检查网络与账号。
            throw new IllegalStateException("数据源密码解密失败（主密钥可能已轮换）: " + e.getMessage(), e);
        }
        Properties props = new Properties();
        props.setProperty("user", StringUtils.defaultString(datasource.getUsername()));
        props.setProperty("password", StringUtils.defaultString(plain));
        // 元数据读取不需要事务保证，设置只读连接可以避免在客户库上留下锁
        props.setProperty("readOnly", "true");

        try (Connection connection = DriverManager.getConnection(datasource.getJdbcUrl(), props)) {
            connection.setReadOnly(true);
            DatabaseMetaData meta = connection.getMetaData();
            boolean mysql = isMysql(meta);
            Set<String> systemSchemas = mysql ? MYSQL_SYSTEM_SCHEMAS : PG_SYSTEM_SCHEMAS;
            // schema 参数为空时用驱动给的默认值：PG 取 public、MySQL 取库名。
            String effectiveSchema = StringUtils.defaultIfBlank(schema, connection.getSchema());
            if (StringUtils.isBlank(effectiveSchema)) {
                effectiveSchema = mysql ? connection.getCatalog() : "public";
            }
            log.info("开始内省: url={} schema={} mysql={} 取样例={}",
                    safeUrl(datasource.getJdbcUrl()), effectiveSchema, mysql, withSamples);
            return readTables(connection, meta, effectiveSchema, systemSchemas, withSamples);
        } catch (SQLException e) {
            // 连不上必须抛：返回空列表会被上层当成"这个库没有表"， 而真相是"连不上"——两者的处置完全相反（前者去建表，后者去查网络）
            throw new IllegalStateException("读取表结构失败: " + e.getMessage(), e);
        }
    }

    private List<IntrospectedTable> readTables(Connection connection, DatabaseMetaData meta,
                                               String schema, Set<String> systemSchemas,
                                               boolean withSamples) throws SQLException {
        List<IntrospectedTable> tables = new ArrayList<>();
        // 只取 TABLE，不取 VIEW/"SYSTEM TABLE"：视图在语义层里当表用会让人以为能改， 而它实际是另一张表的投影，口径对不上时极难查
        try (ResultSet rs = meta.getTables(connection.getCatalog(), schema, "%",
                new String[]{"TABLE"})) {
            while (rs.next() && tables.size() < MAX_TABLES) {
                String tableName = rs.getString("TABLE_NAME");
                String tableSchema = rs.getString("TABLE_SCHEM");
                if (StringUtils.isBlank(tableName)) {
                    continue;
                }
                // 双保险：即便驱动没按 schema 过滤，这里也挡一次
                if (tableSchema != null && systemSchemas.contains(tableSchema.toLowerCase())) {
                    continue;
                }
                if (isSystemTableName(tableName)) {
                    continue;
                }
                String comment = rs.getString("REMARKS");
                List<IntrospectedColumn> columns = readColumns(connection, meta, schema, tableName, withSamples);
                if (columns.isEmpty()) {
                    // 没有列的表不返回：它在语义层里无法参与任何查询， 而返回一个空表节点会让编辑器里出现"点开什么都没有"的行
                    continue;
                }
                tables.add(IntrospectedTable.builder()
                        // 非默认 schema 时把前缀并进表名：否则编译出的 SQL 缺前缀， 执行报 relation does not exist（见 IntrospectedTable#name 的说明）
                        .name(qualify(tableSchema, tableName))
                        .comment(StringUtils.trimToNull(comment))
                        .columns(columns)
                        .build());
            }
        }
        if (tables.size() >= MAX_TABLES) {
            log.warn("内省表数达到上限 {}，其余已忽略。客户库表太多时应按 schema 分批内省",
                    MAX_TABLES);
        }
        return tables;
    }

    private List<IntrospectedColumn> readColumns(Connection connection, DatabaseMetaData meta,
                                                 String schema, String tableName,
                                                 boolean withSamples) throws SQLException {
        // 主键列要先拿到：join 推导靠 ID 角色找入口，而主键信息不在数据列的结果集里
        Set<String> pkColumns = new java.util.HashSet<>();
        try (ResultSet pk = meta.getPrimaryKeys(connection.getCatalog(), schema, tableName)) {
            while (pk.next()) {
                pkColumns.add(pk.getString("COLUMN_NAME"));
            }
        }

        List<IntrospectedColumn> columns = new ArrayList<>();
        try (ResultSet rs = meta.getColumns(connection.getCatalog(), schema, tableName, "%")) {
            while (rs.next()) {
                String name = rs.getString("COLUMN_NAME");
                if (StringUtils.isBlank(name)) {
                    continue;
                }
                String typeName = rs.getString("TYPE_NAME");
                int size = rs.getInt("COLUMN_SIZE");
                int scale = rs.getInt("DECIMAL_DIGITS");
                String dataType = formatType(typeName, size, scale);
                boolean nullable = rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls;
                String comment = rs.getString("REMARKS");
                boolean pk = pkColumns.contains(name);
                List<String> samples = withSamples
                        ? readSamples(connection, tableName, name, typeName)
                        : List.of();
                columns.add(IntrospectedColumn.builder()
                        .name(name)
                        .dataType(dataType)
                        .nullable(nullable)
                        .comment(StringUtils.trimToNull(comment))
                        .primaryKey(pk)
                        .sampleValues(samples)
                        .build());
            }
        }
        return columns;
    }

    /** 取几个样例值。 */
    private List<String> readSamples(Connection connection, String tableName,
                                     String columnName, String typeName) {
        // 明确跳过二进制/大文本：读它们的意义不大，而代价可能是把整个 BLOB 拉进内存
        String lower = StringUtils.defaultString(typeName).toLowerCase();
        if (lower.contains("blob") || lower.contains("bytea") || lower.contains("binary")
                || lower.contains("text") || lower.contains("json")) {
            return List.of();
        }
        String sql = "SELECT DISTINCT " + quote(columnName) + " FROM " + quote(tableName)
                + " WHERE " + quote(columnName) + " IS NOT NULL LIMIT " + SAMPLE_LIMIT;
        List<String> out = new ArrayList<>();
        try (Statement st = connection.createStatement()) {
            st.setMaxRows(SAMPLE_LIMIT);
            // 只读超时，防止在客户的大表上挂住
            st.setQueryTimeout(5);
            try (ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    String v = rs.getString(1);
                    if (StringUtils.isNotBlank(v)) {
                        // 截断到 64 字符：样例值只用于"让人认出这是什么"， 整段塞进 prompt 会挤掉真正有用的表结构描述
                        out.add(StringUtils.abbreviate(v, 64));
                    }
                }
            }
        } catch (SQLException e) {
            log.debug("取样例值失败（忽略）: {}.{} - {}", tableName, columnName, e.getMessage());
            return List.of();
        }
        return out;
    }

    /** 给表名加 schema 前缀。 */
    private String qualify(String schema, String tableName) {
        if (StringUtils.isBlank(schema)) {
            return tableName;
        }
        String lower = schema.toLowerCase();
        if ("public".equals(lower) || lower.startsWith("pg_") || "information_schema".equals(lower)) {
            return tableName;
        }
        // MySQL 的 schema 就是库名：加前缀在 MySQL 里不合法（库名要用反引号， 而跨库查询在 MySQL 里写法不同）。
        return schema + "." + tableName;
    }

    /** 类型串：varchar(64) / numeric(12,2) / int4 */
    private String formatType(String typeName, int size, int scale) {
        String type = StringUtils.defaultString(typeName).toLowerCase();
        if (type.contains("char") && size > 0) {
            return type + "(" + size + ")";
        }
        if ((type.contains("numeric") || type.contains("decimal")) && size > 0) {
            return scale > 0 ? type + "(" + size + "," + scale + ")" : type + "(" + size + ")";
        }
        return type;
    }

    /** 系统表名兜底判断。 */
    private boolean isSystemTableName(String tableName) {
        String lower = tableName.toLowerCase();
        return lower.startsWith("pg_") || lower.startsWith("sql_")
                || lower.startsWith("information_schema.");
    }

    private boolean isMysql(DatabaseMetaData meta) throws SQLException {
        String product = meta.getDatabaseProductName();
        return product != null && product.toLowerCase().contains("mysql");
    }

    /** 标识符加引号。 */
    private String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    /** 日志里不打印完整 URL（可能带密码） */
    private String safeUrl(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "";
        }
        int q = jdbcUrl.indexOf('?');
        return q > 0 ? jdbcUrl.substring(0, q) : jdbcUrl;
    }
}
