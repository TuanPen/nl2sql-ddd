package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 编译产物：命名参数 SQL + 参数 Map + 结果列别名。 */
@Data
public class CompiledSqlVO {

    private static final Pattern NAMED = Pattern.compile(":p(\\d+)");

    /** 命名参数 SQL（:p0 形式） */
    private String sql;

    /** 参数名 → 绑定值，key 为 p0/p1… */
    private Map<String, Object> params;

    /** 结果列别名，顺序即 SELECT 顺序；表头与图表标签都读它 */
    private List<String> selectColumns;

    public CompiledSqlVO() {
        this.params = Map.of();
        this.selectColumns = List.of();
    }

    public CompiledSqlVO(String sql, Map<String, Object> params, List<String> selectColumns) {
        this.sql = sql;
        this.params = params == null ? Map.of() : params;
        this.selectColumns = selectColumns == null ? List.of() : List.copyOf(selectColumns);
    }

    /** 按顺序取值，仅供展示与日志；执行一律用 {@link #getParams()}。 */
    public List<Object> paramValues() {
        return new ArrayList<>(params.values());
    }

    /** 参数化自检：占位符与参数必须双向一致。 */
    public void verify() {
        Set<Integer> inSql = new TreeSet<>();
        Matcher matcher = NAMED.matcher(sql == null ? "" : sql);
        while (matcher.find()) {
            inSql.add(Integer.parseInt(matcher.group(1)));
        }

        Set<String> expected = new TreeSet<>();
        for (Integer index : inSql) {
            expected.add("p" + index);
        }
        Set<String> actual = new TreeSet<>(params.keySet());

        if (!expected.equals(actual)) {
            Set<String> missing = new TreeSet<>(expected);
            missing.removeAll(actual);
            Set<String> unused = new TreeSet<>(actual);
            unused.removeAll(expected);
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "SQL 占位符与参数不一致：缺少 " + missing + "，多余 " + unused,
                    "编译器内部错误，请检查过滤条件与时间区间的参数收集");
        }

        // 编号必须连续：出现 p0、p2 说明中间漏了一个，多半是某个分支提前 return 了
        int cursor = 0;
        for (Integer index : inSql) {
            if (index != cursor++) {
                throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                        "SQL 参数编号不连续，可能漏收集参数：" + inSql,
                        "编译器内部错误，请检查分支是否提前返回");
            }
        }
    }
}
