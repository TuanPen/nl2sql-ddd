package vip.changpeng.nl2sql.domain.meta.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

/** 表关联元数据（一条边）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaRelationEntity {

    /** 左表 */
    private String leftTable;

    /** 左列 */
    private String leftColumn;

    /** 右表 */
    private String rightTable;

    /** 右列 */
    private String rightColumn;

    /** 关联类型 */
    private RelationTypeEnumVO relType;

    /** 关联说明，如"订单明细 -> 订单" */
    private String description;

    /** 确认状态 */
    private ReviewStatusEnumVO reviewStatus;

    /** 这条边是否涉及某张表。 */
    public boolean involves(String tableName) {
        return StringUtils.equals(leftTable, tableName) || StringUtils.equals(rightTable, tableName);
    }

    /** 给定一端表名，返回另一端的表名；不涉及该表时返回 null。 */
    public String otherSide(String tableName) {
        if (StringUtils.equals(leftTable, tableName)) {
            return rightTable;
        }
        if (StringUtils.equals(rightTable, tableName)) {
            return leftTable;
        }
        return null;
    }

    /** 仅供日志与异常使用，避免把裸列名散落在消息里。 */
    public String edgeText() {
        return leftTable + "." + leftColumn + " -> " + rightTable + "." + rightColumn;
    }
}
