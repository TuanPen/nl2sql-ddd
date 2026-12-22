package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 一次查询的结果表。 */
@Getter
public class QueryResultVO {

    /** 结果列标签，顺序即 SELECT 顺序 */
    private final List<String> columns;

    /** 行数据，每行长度与 {@link #columns} 一致 */
    private final List<List<Object>> rows;

    /** 是否因行数上限被截断：截断时前端的"总计"不能当成真实总数 */
    private final boolean truncated;

    private final long elapsedMillis;

    /** 被脱敏的列名：前端据此提示"部分字段已隐藏" */
    private final List<String> maskedColumns;

    public QueryResultVO(List<String> columns, List<List<Object>> rows,
                         boolean truncated, long elapsedMillis, List<String> maskedColumns) {
        this.columns = columns == null ? List.of() : List.copyOf(columns);
        this.rows = rows == null ? List.of() : List.copyOf(rows);
        this.truncated = truncated;
        this.elapsedMillis = elapsedMillis;
        this.maskedColumns = maskedColumns == null ? List.of() : List.copyOf(maskedColumns);
    }

    public static QueryResultVO empty() {
        return new QueryResultVO(List.of(), List.of(), false, 0L, List.of());
    }

    public int rowCount() {
        return rows.size();
    }

    public boolean emptyResult() {
        return rows.isEmpty();
    }

    /** 一个值都没有：没有行，或者只有一行且整行都是 null。 */
    public boolean hasNoData() {
        if (rows.isEmpty()) {
            return true;
        }
        if (rows.size() > 1) {
            return false;
        }
        for (Object value : rows.get(0)) {
            if (value != null) {
                return false;
            }
        }
        return true;
    }

    public boolean masked() {
        return !maskedColumns.isEmpty();
    }

    /** 列名 → 下标；找不到返回 -1（列名大小写不敏感，MySQL 与 PG 的大小写规则不一致） */
    public int columnIndex(String column) {
        if (column == null) {
            return -1;
        }
        String target = column.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i) != null && columns.get(i).toLowerCase(Locale.ROOT).equals(target)) {
                return i;
            }
        }
        return -1;
    }

    public Object value(int rowIndex, String column) {
        int index = columnIndex(column);
        if (index < 0 || rowIndex < 0 || rowIndex >= rows.size()) {
            return null;
        }
        List<Object> row = rows.get(rowIndex);
        return index < row.size() ? row.get(index) : null;
    }

    /** 单行转 Map（保序），作答合成与打码都按列名处理 */
    public Map<String, Object> rowAsMap(int rowIndex) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (rowIndex < 0 || rowIndex >= rows.size()) {
            return map;
        }
        List<Object> row = rows.get(rowIndex);
        for (int i = 0; i < columns.size(); i++) {
            map.put(columns.get(i), i < row.size() ? row.get(i) : null);
        }
        return map;
    }

    /** 全部行转 Map，便于模板渲染与序列化 */
    public List<Map<String, Object>> rowsAsMaps() {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            out.add(rowAsMap(i));
        }
        return out;
    }
}
