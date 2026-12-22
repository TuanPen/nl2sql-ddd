package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Builder;
import lombok.Data;
import lombok.Singular;

import java.util.List;
import java.util.Set;

/** SQL 结构摘要：这条 SQL 用了哪些表、列、函数、子查询有多深。 */
@Data
@Builder
public class SqlAstSummaryVO {

    /** 顶层语句类型（SELECT / {ORDER_BY} / INSERT …），仅用于报错文案 */
    private String kind;

    /** 是否只读（顶层是 SELECT / ORDER_BY / UNION 之一） */
    private boolean readOnly;

    /** 主查询 FROM/JOIN 子树里的表名；识别不出来时为空 */
    @Singular
    private Set<String> mainTables;

    /** 全部出现过的表（含子查询里的） */
    @Singular
    private Set<String> allTables;

    /** 列引用（已去掉 * 与限定前缀，保留原始大小写） */
    @Singular
    private Set<String> columnRefs;

    /** 表别名与列别名：它们不是列，不能拿去做列白名单校验 */
    @Singular
    private Set<String> aliases;

    /** 具名函数（大写） */
    @Singular
    private Set<String> functions;

    /** SELECT 嵌套层数：只有一个主查询时为 1 */
    private int selectDepth;

    /** 是否已声明行数上限（LIMIT n / FETCH FIRST n） */
    private boolean hasFetch;

    /** 是否含 OFFSET：有 OFFSET 没 LIMIT 时不能简单追加 LIMIT（语法非法） */
    private boolean hasOffset;

    /** 是否识别到主查询的 FROM；识别不到说明结构不是普通 SELECT */
    private boolean mainQueryLocated;

    /** 便于日志排查的表清单快照 */
    public List<String> tableList() {
        return allTables == null ? List.of() : List.copyOf(allTables);
    }
}
