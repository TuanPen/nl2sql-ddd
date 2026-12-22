package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Map;

/** 模型直写的那条 SQL，以及它替用户做的假设。 */
@Getter
@Builder
public class FreeformSqlVO {

    /** 一句话说明它怎么算的；不含 SQL，给人看 */
    private final String reasoning;

    /** 单条只读 SQL；null 表示这一轮没有 SQL */
    private final String sql;

    /** 模型声称用到的表。 */
    @Builder.Default
    private final List<String> tablesUsed = List.of();

    /** 模型替用户做的假设，一条一句 */
    @Builder.Default
    private final List<String> assumptions = List.of();

    /** SELECT 别名 → 中文表头。 */
    @Builder.Default
    private final Map<String, String> labels = Map.of();

    /** 哪几个别名是维度（图表 x 轴）；没有这一项只能按"值是不是数字"猜 */
    @Builder.Default
    private final List<String> dimensions = List.of();

    /** 模型认为写不出来的原因 */
    private final String refuse;

    /** 要问用户的问题；非空表示这一轮故意没有 SQL */
    @Builder.Default
    private final List<FreeformClarifyVO> clarify = List.of();

    /** 有没有可执行的 SQL。 */
    public boolean executable() {
        return StringUtils.isNotBlank(sql);
    }

    /** 是不是明确拒答 */
    public boolean refused() {
        return StringUtils.isNotBlank(refuse);
    }

    /** 这一轮是不是"要先问用户" */
    public boolean needsClarify() {
        return clarify.stream().anyMatch(FreeformClarifyVO::valid);
    }

    /** 日志用：只报形状，不报 SQL 正文（可能含业务数据） */
    public String shape() {
        return "sqlLen=" + (sql == null ? 0 : sql.length())
                + " tables=" + tablesUsed.size()
                + " assumptions=" + assumptions.size()
                + " clarify=" + clarify.size();
    }
}
