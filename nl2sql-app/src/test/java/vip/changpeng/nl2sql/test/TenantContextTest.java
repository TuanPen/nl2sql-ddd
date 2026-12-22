package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.common.TenantContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 租户上下文单元测试：生效租户与操作者归属是两个独立的语义。 */
class TenantContextTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void should_keep_effective_and_operator_tenant_separately() {
        TenantContext.set(12L, TenantConstants.PLATFORM_TENANT_ID);

        assertEquals(12L, TenantContext.getTenantId());
        assertEquals(TenantConstants.PLATFORM_TENANT_ID, TenantContext.getOperatorTenantId());
        assertFalse(TenantContext.isPlatformView());
    }

    @Test
    void should_detect_platform_view() {
        TenantContext.set(TenantConstants.PLATFORM_TENANT_ID, TenantConstants.PLATFORM_TENANT_ID);

        assertTrue(TenantContext.isPlatformView());
    }

    @Test
    void should_return_null_before_set_and_after_clear() {
        assertNull(TenantContext.getTenantId());

        TenantContext.set(3L, 3L);
        TenantContext.clear();

        assertNull(TenantContext.getTenantId());
        assertNull(TenantContext.getOperatorTenantId());
        assertFalse(TenantContext.isPlatformView());
    }
}
