package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 列敏感判定。 */
class ColumnSensitiveTest {

    private MetaTableEntity table(Boolean sensitive) {
        return MetaTableEntity.builder()
                .name("t_order").bizName("订单").queryable(true).sensitive(sensitive).build();
    }

    private MetaColumnEntity column(Boolean sensitive) {
        return MetaColumnEntity.builder()
                .tableName("t_order").name("amount").bizName("金额").dataType("numeric")
                .role(ColumnRoleEnumVO.MEASURE).queryable(true).sensitive(sensitive).build();
    }

    @Test
    @DisplayName("列未标记、表也不敏感 → 不敏感（回归：以前这里恒为 true）")
    void unsetColumnOnNormalTableIsNotSensitive() {
        assertFalse(column(null).isSensitive(table(false)));
        assertFalse(column(null).isSensitive(table(null)));
    }

    @Test
    @DisplayName("列未标记但整表敏感 → 继承为敏感")
    void unsetColumnOnSensitiveTableInherits() {
        assertTrue(column(null).isSensitive(table(true)));
    }

    @Test
    @DisplayName("列级显式 false 优先于整表敏感：允许单列放行")
    void columnLevelOverridesTableLevel() {
        assertFalse(column(false).isSensitive(table(true)));
        assertTrue(column(true).isSensitive(table(false)));
    }

    @Test
    @DisplayName("拿不到所属表时按不敏感处理，不阻断查询")
    void missingOwnerDoesNotBlock() {
        assertFalse(column(null).isSensitive(null));
    }
}
