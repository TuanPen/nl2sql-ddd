package vip.changpeng.nl2sql.domain.meta.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

import java.util.List;
import java.util.Map;

/** 列元数据。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaColumnEntity {

    /** 所属表名 */
    private String tableName;

    /** 列名 */
    private String name;

    /** 业务名，来自库注释或人工维护 */
    private String bizName;

    /** 物理类型 */
    private String dataType;

    /** 列角色，决定是否进 prompt */
    private ColumnRoleEnumVO role;

    /** 业务含义说明，写明坑点（如"标价不是成交价"） */
    private String description;

    /** 口语别名 */
    private List<String> aliases;

    /** 枚举字典 {编码:中文} */
    private Map<String, String> options;

    /** 同表内展示顺序 */
    private Integer ord;

    /** 是否可查询；null 表示继承表级设置 */
    private Boolean queryable;

    /** 单位（元/单/%） */
    private String unit;

    /** 是否可空 */
    private Boolean nullable;

    /** 样例值，供 prompt 参考 */
    private List<String> sampleValues;

    /** 是否敏感列，命中后需打码 */
    private Boolean sensitive;

    /** 确认状态 */
    private ReviewStatusEnumVO reviewStatus;

    /** 表名.列名，SQL 编译与 IR 校验都用这个写法定位列。 */
    public String qualifiedName() {
        return tableName + "." + name;
    }

    /** 物理类型；被写成角色码时返回 null。 */
    public String physicalType() {
        if (dataType == null || dataType.isBlank()) {
            return null;
        }
        return ColumnRoleEnumVO.getByCode(dataType.trim()) == null ? dataType : null;
    }

    /** 该列是否展开进 prompt。 */
    public boolean isPromptVisible() {
        return role != null && role.isPromptVisible();
    }

    /** 名字看起来是主键 / 外键（id、xxx_id）。 */
    public boolean looksLikeKey() {
        String value = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return "id".equals(value) || value.endsWith("_id");
    }

    /** 是否可以作为分组维度或过滤条件交给模型。 */
    public boolean isAskable(MetaTableEntity owner) {
        if (Boolean.FALSE.equals(queryable)) {
            return false;
        }
        if (looksLikeKey() || isSensitive(owner)) {
            return false;
        }
        return ColumnRoleEnumVO.ID != role && ColumnRoleEnumVO.FK != role;
    }

    /** 是否下发给通道 B（模型直写 SQL）。 */
    public boolean isFreeformVisible(MetaTableEntity owner) {
        if (Boolean.FALSE.equals(queryable)) {
            return false;
        }
        if (isSensitive(owner)) {
            return false;
        }
        return name != null && !name.isBlank();
    }

    /** 是否敏感列：列级优先，未设置时继承表级。 */
    public boolean isSensitive(MetaTableEntity owner) {
        if (sensitive != null) {
            return sensitive;
        }
        return owner != null && owner.isSensitive();
    }
}
