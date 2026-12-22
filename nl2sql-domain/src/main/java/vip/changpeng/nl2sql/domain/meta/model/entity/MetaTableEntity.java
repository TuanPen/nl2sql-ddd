package vip.changpeng.nl2sql.domain.meta.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 表元数据。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaTableEntity {

    /** 表名 */
    private String name;

    /** 业务名 */
    private String bizName;

    /** 表说明 */
    private String description;

    /** 口语别名 */
    private List<String> aliases;

    /** 展示顺序 */
    private Integer ord;

    /** 粒度：一行代表什么 */
    private String grain;

    /** 是否对外可问 */
    private Boolean queryable;

    /** 整表敏感 */
    private Boolean sensitive;

    /** 确认状态 */
    private ReviewStatusEnumVO reviewStatus;

    /** 本表的列 */
    @Builder.Default
    private List<MetaColumnEntity> columns = new ArrayList<>();

    /** 按列名查找，忽略大小写。 */
    public Optional<MetaColumnEntity> findColumn(String columnName) {
        if (columnName == null || columns == null) {
            return Optional.empty();
        }
        return columns.stream()
                .filter(column -> columnName.equalsIgnoreCase(column.getName()))
                .findFirst();
    }

    /** 展开进 prompt 的列：只有 DIM / ENUM / TIME。 */
    public List<MetaColumnEntity> promptVisibleColumns() {
        if (columns == null) {
            return List.of();
        }
        return columns.stream()
                .filter(MetaColumnEntity::isPromptVisible)
                .toList();
    }

    /** 整表展开时交给模型的列：可提问 + 角色可见。 */
    public List<MetaColumnEntity> askableColumns() {
        if (columns == null) {
            return List.of();
        }
        return columns.stream()
                .filter(MetaColumnEntity::isPromptVisible)
                .filter(column -> column.isAskable(this))
                .toList();
    }

    /** 是否可被检索。 */
    public boolean isQueryable() {
        return !Boolean.FALSE.equals(queryable);
    }

    /** 是否整表敏感。 */
    public boolean isSensitive() {
        return Boolean.TRUE.equals(sensitive);
    }

    public void addColumn(MetaColumnEntity column) {
        if (columns == null) {
            columns = new ArrayList<>();
        }
        columns.add(column);
    }
}
