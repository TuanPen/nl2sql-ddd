package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.config.SecretProperties;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据源配置与凭据解密。 */
@SpringBootTest
class DatasourceTest {

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @Autowired
    private SecretBox secretBox;

    @Test
    @DisplayName("erp 数据源：取得到、已启用、密码解得开、真能连上")
    void erpDatasourceConnects() throws Exception {
        DatasourceEntity erp = datasourceRepository.findByCode("erp");
        assertNotNull(erp, "库里的 erp 数据源不见了");
        assertEquals("active", erp.getStatus().getCode());
        assertTrue(erp.usable());
        assertTrue(erp.getJdbcUrl().startsWith("jdbc:mysql:"), "erp 业务库是 MySQL，不是 PG");
        assertTrue(erp.getMaxRows() > 0 && erp.getQueryTimeoutSeconds() > 0, "执行约束不能是 0");

        String password = secretBox.decrypt(erp.getPasswordEnc());
        assertFalse(password.isBlank(), "解密出空密码说明密文或密钥有一个不对");

        try (Connection connection = DriverManager.getConnection(
                erp.getJdbcUrl(), erp.getUsername(), password);
             Statement statement = connection.createStatement()) {
            assertTrue(connection.isValid(5), "连接建立但不可用");
            // 用 docs/37 §4.1 的标准答案对一下：销售订单 533 张
            try (ResultSet rs = statement.executeQuery("select count(*) from sd_sales_order")) {
                assertTrue(rs.next());
                assertEquals(533, rs.getInt(1), "行数对不上，可能连错了库（业务库 vs 平台库）");
            }
        }
    }

    @Test
    @DisplayName("按 id 取与按 code 取指向同一条记录")
    void findByIdAndCodeAgree() {
        DatasourceEntity byCode = datasourceRepository.findByCode("erp");
        assertNotNull(byCode);
        DatasourceEntity byId = datasourceRepository.findById(byCode.getId());
        assertNotNull(byId);
        assertEquals(byCode.getJdbcUrl(), byId.getJdbcUrl());
        assertEquals(byCode.getPasswordEnc(), byId.getPasswordEnc());
    }

    @Test
    @DisplayName("加解密往返：格式为 v<ver>:<iv>:<cipher> 且每次 IV 不同")
    void encryptDecryptRoundTrip() {
        String cipher1 = secretBox.encrypt("p@ssw0rd");
        String cipher2 = secretBox.encrypt("p@ssw0rd");

        assertTrue(cipher1.startsWith("v1:"), "版本前缀丢了，密钥轮换时会无法按代解密");
        assertEquals(3, cipher1.split(":").length);
        assertFalse(cipher1.equals(cipher2), "同一明文两次密文相同说明 IV 复用了");
        assertEquals("p@ssw0rd", secretBox.decrypt(cipher1));
        assertEquals("p@ssw0rd", secretBox.decrypt(cipher2));
    }

    @Test
    @DisplayName("密钥不对时报可读错误，而不是抛 AEADBadTagException")
    void wrongKeyGivesReadableError() {
        // 另一把 32 字节密钥
        SecretProperties other = new SecretProperties();
        other.setKey(SecretBox.generateKey());
        SecretBox another = new SecretBox(other);
        String cipher = another.encrypt("secret");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> secretBox.decrypt(cipher));
        assertTrue(error.getMessage().contains("主密钥与密文不匹配"), error.getMessage());
    }

    @Test
    @DisplayName("未知状态按停用处理，不能让错值静默生效")
    void unknownStatusIsDisabled() {
        assertEquals(DatasourceStatusEnumVO.DISABLED, DatasourceStatusEnumVO.of("enable"));
        assertEquals(DatasourceStatusEnumVO.DISABLED, DatasourceStatusEnumVO.of(null));
        assertEquals(DatasourceStatusEnumVO.ACTIVE, DatasourceStatusEnumVO.of(" ACTIVE "));
        assertFalse(DatasourceStatusEnumVO.of("enable").usable());
    }
}
