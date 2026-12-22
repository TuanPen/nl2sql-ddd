package vip.changpeng.nl2sql.domain.sqlgen.service.validate;

import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import vip.changpeng.nl2sql.types.common.Identifiers;

/** IR 校验的上下文：被改写的 IR + 语义模型 + 问题与日志收集器。 */
public class IrValidateContext {

    /** 提示里最多列多少个字段：够模型认出该写哪个，又不至于把自愈 prompt 撑爆 */
    private static final int MAX_HINT_COLUMNS = 20;

    /** 生效的 IR，过滤器可原地修正；判为无法修复时置空 */
    private QueryIRVO ir;

    /** 语义模型快照（只读） */
    private final SemanticModelAggregate model;

    /** 用户原话，用于判定"按时间排"这类只能从问句推断的属性 */
    private final String question;

    private final List<String> logs = new ArrayList<>();

    private final List<IrIssueVO> issues = new ArrayList<>();

    public IrValidateContext(QueryIRVO ir, SemanticModelAggregate model, String question) {
        this.ir = ir;
        this.model = model;
        this.question = question == null ? "" : question;
    }

    public QueryIRVO getIr() {
        return ir;
    }

    /** 判为无法继续时由过滤器置空，后续环全部跳过。 */
    public void abandon() {
        this.ir = null;
    }

    public boolean abandoned() {
        return ir == null;
    }

    public SemanticModelAggregate getModel() {
        return model;
    }

    public String getQuestion() {
        return question;
    }

    public List<String> getLogs() {
        return logs;
    }

    public List<IrIssueVO> getIssues() {
        return issues;
    }

    /** 记一条过程日志（进 SSE 的 stage，也是排障材料）。 */
    public void log(String message) {
        if (StringUtils.isNotBlank(message)) {
            logs.add(message);
        }
    }

    public void error(String location, String message, String hint) {
        issues.add(IrIssueVO.error(location, message, hint));
    }

    public void warn(String location, String message, String hint) {
        issues.add(IrIssueVO.warn(location, message, hint));
    }

    /** 是否已经出现阻断性问题（后续环可以据此避免无意义的重复报错）。 */
    public boolean blocked() {
        return issues.stream().anyMatch(IrIssueVO::blocking);
    }

    /** 解析「表.列」，只认可检索的表。 */
    public Optional<MetaColumnEntity> resolveColumn(String qualifiedName) {
        return model == null ? Optional.empty() : model.findColumn(qualifiedName);
    }

    /** 解析纯列名：全库唯一时才算数，同名多列返回空（要求调用方给全限定名）。 */
    public Optional<MetaColumnEntity> resolveBareColumn(String columnName) {
        if (model == null || StringUtils.isBlank(columnName)) {
            return Optional.empty();
        }
        List<MetaColumnEntity> hits = model.retrievableTables().stream()
                .map(table -> table.findColumn(columnName))
                .flatMap(Optional::stream)
                .toList();
        return hits.size() == 1 ? Optional.of(hits.get(0)) : Optional.empty();
    }

    /** 找某列的宿主表。 */
    public Optional<MetaTableEntity> tableOf(MetaColumnEntity column) {
        if (model == null || column == null) {
            return Optional.empty();
        }
        return model.findTable(column.getTableName());
    }

    /** 给自愈用的「真实列清单」。 */
    public String availableColumnsHint(String field) {
        if (model == null || StringUtils.isBlank(field)) {
            return "请使用语义层中已配置的列";
        }
        String trimmed = field.trim();
        String hintTable = Identifiers.tablePart(trimmed);
        if (!hintTable.isEmpty()) {
            String tableName = hintTable;
            Optional<MetaTableEntity> table = model.findTable(tableName);
            if (table.isPresent()) {
                List<MetaColumnEntity> columns = table.get().askableColumns();
                if (columns.isEmpty()) {
                    return "表「" + table.get().getName() + "」没有可用的字段，换一张表或拒答";
                }
                return "表「" + table.get().getName() + "」的可用字段: " + nameWithBiz(columns);
            }
            // 表名也写错了：退回按列名找，别在这一层继续追表名
        }
        String columnPart = Identifiers.columnPart(trimmed);
        List<MetaColumnEntity> similar = model.retrievableTables().stream()
                .flatMap(table -> table.askableColumns().stream())
                .filter(column -> nameRelated(column.getName(), columnPart))
                .toList();
        if (similar.isEmpty()) {
            return "清单里没有「" + trimmed + "」，只能从可用字段里选，不要猜名字";
        }
        return "没有「" + trimmed + "」这一列；名字相近的有: " + qualified(similar);
    }

    /** 表内视角：只给列名 + 业务名，前缀是重复信息 */
    private String nameWithBiz(List<MetaColumnEntity> columns) {
        StringJoiner joiner = new StringJoiner("/");
        columns.stream().limit(MAX_HINT_COLUMNS)
                .forEach(column -> joiner.add(column.getName() + "(" + column.getBizName() + ")"));
        return appendMore(joiner.toString(), columns.size());
    }

    /** 跨表视角：必须给全限定名，否则看不出该写哪张表 */
    private String qualified(List<MetaColumnEntity> columns) {
        StringJoiner joiner = new StringJoiner("/");
        columns.stream().limit(MAX_HINT_COLUMNS)
                .forEach(column -> joiner.add(column.qualifiedName()));
        return appendMore(joiner.toString(), columns.size());
    }

    private String appendMore(String text, int total) {
        return total > MAX_HINT_COLUMNS ? text + " 等 " + total + " 个" : text;
    }

    /** 名字相关：双向包含，够粗但不会漏——这里只要"给出候选"，不求精确匹配 */
    private boolean nameRelated(String columnName, String wanted) {
        if (StringUtils.isBlank(columnName) || StringUtils.isBlank(wanted)) {
            return false;
        }
        String left = columnName.toLowerCase(Locale.ROOT);
        String right = wanted.toLowerCase(Locale.ROOT);
        return left.contains(right) || right.contains(left);
    }
}
