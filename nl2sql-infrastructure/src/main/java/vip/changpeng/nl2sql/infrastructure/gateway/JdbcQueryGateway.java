package vip.changpeng.nl2sql.infrastructure.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IQueryExecutePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryErrorEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryOptionsVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLInvalidAuthorizationSpecException;
import java.sql.SQLSyntaxErrorException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientConnectionException;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** JDBC 查询执行。 */
@Component
public class JdbcQueryGateway implements IQueryExecutePort {

    private static final Logger log = LoggerFactory.getLogger(JdbcQueryGateway.class);

    /** 与 SQL 编译器的命名参数约定一致：:p0、:p1… */
    private static final Pattern NAMED_PARAM = Pattern.compile(":p(\\d+)");

    private static final String PARAM_PREFIX = "p";

    /** 报错信息只留首行：JDBC 的多行 message 里常带整段 SQL 与内部栈 */
    private static final int MESSAGE_MAX_LENGTH = 200;

    private final JdbcDataSourceRegistry registry;

    public JdbcQueryGateway(JdbcDataSourceRegistry registry) {
        this.registry = registry;
    }

    @Override
    public QueryResultVO execute(DatasourceEntity datasource, String sql,
                                 Map<String, Object> params, QueryOptionsVO options) {
        if (datasource == null) {
            throw new AppException(QueryErrorEnumVO.CONNECTION.getCode(), "没有指定数据源");
        }
        if (sql == null || sql.isBlank()) {
            throw new AppException(QueryErrorEnumVO.SYNTAX.getCode(), "SQL 为空，无法执行");
        }

        int maxRows = options == null
                ? datasource.getMaxRows() : options.maxRowsOr(datasource.getMaxRows());
        int timeoutSeconds = options == null
                ? datasource.getQueryTimeoutSeconds()
                : options.queryTimeoutSecondsOr(datasource.getQueryTimeoutSeconds());

        BoundSql bound = rewrite(sql);
        long startedAt = System.currentTimeMillis();

        try (Connection connection = registry.dataSourceOf(datasource).getConnection()) {
            if (datasource.isReadOnly()) {
                // 数据源级只读是双保险的第一道：账号本身也应是只读账号， 但不能假设每个环境都配对了
                connection.setReadOnly(true);
            }
            try (PreparedStatement statement = connection.prepareStatement(bound.sql)) {
                statement.setQueryTimeout(timeoutSeconds);
                // +1 用于判别截断，见类注释
                statement.setMaxRows(maxRows + 1);
                bindParams(statement, bound.keys, params);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return read(resultSet, maxRows, startedAt);
                }
            }
        } catch (SQLException e) {
            throw translate(datasource, e);
        }
    }

    // 结果读取

    private QueryResultVO read(ResultSet resultSet, int maxRows, long startedAt) throws SQLException {
        ResultSetMetaData meta = resultSet.getMetaData();
        int columnCount = meta.getColumnCount();

        List<String> columns = new ArrayList<>(columnCount);
        for (int i = 1; i <= columnCount; i++) {
            columns.add(labelOf(meta, i));
        }

        List<List<Object>> rows = new ArrayList<>();
        boolean truncated = false;
        while (resultSet.next()) {
            if (rows.size() >= maxRows) {
                truncated = true;
                break;
            }
            List<Object> row = new ArrayList<>(columnCount);
            for (int i = 1; i <= columnCount; i++) {
                row.add(normalize(resultSet.getObject(i)));
            }
            rows.add(row);
        }
        long elapsed = System.currentTimeMillis() - startedAt;
        if (truncated) {
            log.info("查询结果被行数上限截断: rows={} maxRows={}", rows.size(), maxRows);
        }
        return new QueryResultVO(columns, rows, truncated, elapsed, List.of());
    }

    /** 标签优先：select sum(x) as v 的列名应当是 v，而不是 sum(x) */
    private String labelOf(ResultSetMetaData meta, int index) throws SQLException {
        String label = meta.getColumnLabel(index);
        if (label != null && !label.isBlank()) {
            return label;
        }
        String name = meta.getColumnName(index);
        return name == null ? ("col" + index) : name;
    }

    /** 类型归一：只把 JDBC 专有类型换成 java.time，其余原样。 */
    private Object normalize(Object raw) {
        if (raw instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (raw instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (raw instanceof Time time) {
            return time.toLocalTime();
        }
        return raw;
    }

    // 参数绑定

    /** 命名参数转 JDBC 占位符，同时记录出现顺序。 */
    private BoundSql rewrite(String sql) {
        Matcher matcher = NAMED_PARAM.matcher(sql);
        List<String> keys = new ArrayList<>();
        StringBuilder out = new StringBuilder(sql.length());
        int last = 0;
        while (matcher.find()) {
            out.append(sql, last, matcher.start()).append('?');
            keys.add(PARAM_PREFIX + matcher.group(1));
            last = matcher.end();
        }
        out.append(sql.substring(last));
        return new BoundSql(out.toString(), keys);
    }

    private void bindParams(PreparedStatement statement, List<String> keys,
                            Map<String, Object> params) throws SQLException {
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            Object value = params == null ? null : params.get(key);
            if (value == null) {
                // 用 setObject(i, null) 而不是 setNull(i, Types.NULL)：后者在部分驱动上要求具体类型
                statement.setObject(i + 1, null);
            } else {
                statement.setObject(i + 1, value);
            }
        }
    }

    // 错误归类

    /** 把 JDBC 异常翻成可判定的类别 + 可执行的修复建议。 */
    private AppException translate(DatasourceEntity datasource, SQLException e) {
        QueryErrorEnumVO type = classify(e);
        String detail = firstLine(e.getMessage());
        log.warn("查询执行失败: datasource={} type={} sqlState={} vendorCode={} msg={}",
                datasource.label(), type.getCode(), e.getSQLState(), e.getErrorCode(), detail);
        return new AppException(type.getCode(), type.getInfo() + ": " + detail, hintOf(type));
    }

    private QueryErrorEnumVO classify(SQLException e) {
        if (e instanceof SQLTimeoutException) {
            return QueryErrorEnumVO.TIMEOUT;
        }
        String state = e.getSQLState();
        if (state != null && state.length() >= 2) {
            String prefix = state.substring(0, 2);
            // 08 连接异常 / 28 认证失败：与 SQL 内容无关
            if ("08".equals(prefix) || "28".equals(prefix)) {
                return QueryErrorEnumVO.CONNECTION;
            }
            // 42501 是 PG 的 insufficient_privilege
            if (state.startsWith("42501")) {
                return QueryErrorEnumVO.PERMISSION;
            }
        }
        // MySQL 1142/1143：表/列无权限
        if (e.getErrorCode() == 1142 || e.getErrorCode() == 1143) {
            return QueryErrorEnumVO.PERMISSION;
        }
        if (state != null && state.length() >= 2) {
            String prefix = state.substring(0, 2);
            // 42 语法或对象不存在 / 23 约束违反：模型改得动
            if ("42".equals(prefix) || "23".equals(prefix)) {
                return QueryErrorEnumVO.SYNTAX;
            }
        }
        // S1xxx 是驱动层错误。
        if (state != null && state.startsWith("S1")) {
            return QueryErrorEnumVO.SYNTAX;
        }
        if (e instanceof SQLSyntaxErrorException) {
            return QueryErrorEnumVO.SYNTAX;
        }
        if (e instanceof SQLInvalidAuthorizationSpecException
                || e instanceof SQLTransientConnectionException) {
            return QueryErrorEnumVO.CONNECTION;
        }
        return QueryErrorEnumVO.UNKNOWN;
    }

    private String hintOf(QueryErrorEnumVO type) {
        return switch (type) {
            case SYNTAX -> "只能执行 SELECT 查询；若表名或列名不存在，只使用【可用字段】里列出的列";
            case TIMEOUT -> "缩小时间范围或减少关联表后重试";
            case PERMISSION -> "该账号无权读取相关表，需管理员授予只读权限（改 SQL 无用，不要重试）";
            case CONNECTION -> "数据源连接失败，请检查网络与账号配置（改 SQL 无用，不要重试）";
            case UNKNOWN -> "请检查 SQL 与数据源状态";
        };
    }

    private String firstLine(String message) {
        if (message == null) {
            return "(无错误信息)";
        }
        int newline = message.indexOf('\n');
        String line = (newline < 0 ? message : message.substring(0, newline)).trim();
        return line.length() <= MESSAGE_MAX_LENGTH ? line : line.substring(0, MESSAGE_MAX_LENGTH) + "…";
    }

    /** 重写后的 SQL 与参数出现顺序 */
    private static final class BoundSql {

        private final String sql;

        private final List<String> keys;

        private BoundSql(String sql, List<String> keys) {
            this.sql = sql;
            this.keys = keys;
        }
    }
}
