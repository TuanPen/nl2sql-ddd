package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 租户仓储集成测试：走真实平台库，验证 DAO → PO → Entity 的完整链路。 */
@SpringBootTest
class TenantRepositoryTest {

    @Resource
    private ITenantRepository tenantRepository;

    @Test
    void should_query_all_tenants() {
        List<TenantEntity> tenants = tenantRepository.findAll();

        assertFalse(tenants.isEmpty(), "租户表为空，请先执行 docs/db/bootstrap.sh");
        assertTrue(tenants.stream().allMatch(item -> item.getTenantCode() != null));
    }

    @Test
    void should_find_default_tenant_by_code() {
        TenantEntity tenant = tenantRepository.findByCode("default");

        assertNotNull(tenant, "未查到 default 租户");
        assertEquals(1L, tenant.getTenantId());
        assertEquals("默认租户", tenant.getTenantName());
        assertEquals(TenantStatusEnumVO.NORMAL, tenant.getStatus());
        assertTrue(tenant.isAvailable(LocalDateTime.now()));
    }

    @Test
    void should_return_null_when_tenant_not_exists() {
        assertNull(tenantRepository.findByCode("not-exists-tenant"));
        assertNull(tenantRepository.findById(999999L));
    }
}
