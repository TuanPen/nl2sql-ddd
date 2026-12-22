package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.openapi.service.impl.OpenAppCredential;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 配额判定与凭证生成的纯单测。 */
class OpenAppQuotaAndCredentialTest {

    // 配额

    @Test
    void exhaustedOnlyWhenUsedReachesLimit() {
        assertFalse(check(5, 4, false).exhausted(), "用 4 个、上限 5，还能建一个");
        assertTrue(check(5, 5, false).exhausted(), "用满就该拒绝");
        assertTrue(check(5, 6, false).exhausted(), "已超限（历史数据）也要拒绝");
    }

    @Test
    void remainingNeverNegative() {
        assertEquals(0, check(5, 9, false).remaining(), "超限时剩余是 0，不是负数（前端会显示成 -4）");
        assertEquals(2, check(5, 3, false).remaining());
    }

    @Test
    void unlimitedAlwaysPasses() {
        QuotaCheckVO quota = check(0, 99, true);
        assertFalse(quota.exhausted(), "不设限时永不超限");
        assertEquals(Integer.MAX_VALUE, quota.remaining());
    }

    @Test
    void hintCarriesBothNumbers() {
        // 只说"已达上限"，运维还得自己去查是哪个数；而他们看到的往往是空列表（数据在别人租户下）
        String hint = check(3, 3, false).hint();
        assertTrue(hint.contains("3"), "hint 要带已用与上限：" + hint);
        assertTrue(hint.contains("上限"), hint);
    }

    @Test
    void zeroLimitIsNotUnlimitedWhenFlagSaysOtherwise() {
        // open_app_quota 的 0 语义：一个都不能建。
        QuotaCheckVO appQuota = check(0, 0, false);
        assertTrue(appQuota.exhausted(), "open_app_quota=0 表示不许开应用");
    }

    // 凭证

    @Test
    void issuedCredentialHasExpectedShape() {
        OpenAppCredential.Issued issued = OpenAppCredential.issue();
        assertTrue(issued.getClientId().startsWith(OpenAppCredential.CLIENT_PREFIX));
        assertTrue(issued.getSecret().startsWith(OpenAppCredential.SECRET_PREFIX));
        // secret = sk_live_(8) + 32 hex = 40 字符；prefix 取前 12 位
        assertEquals(40, issued.getSecret().length());
        assertEquals(12, issued.getSecretPrefix().length());
        assertTrue(issued.getSecret().startsWith(issued.getSecretPrefix()),
                "库里存的前缀必须是实际密钥的前缀，否则密钥管理页认领不上");
    }

    @Test
    void eachIssuedCredentialIsDifferent() {
        OpenAppCredential.Issued a = OpenAppCredential.issue();
        OpenAppCredential.Issued b = OpenAppCredential.issue();
        assertFalse(a.getSecret().equals(b.getSecret()), "每次都必须是新随机数");
        assertFalse(a.getClientId().equals(b.getClientId()));
    }

    @Test
    void prefixOfIsStableAndSafe() {
        String secret = OpenAppCredential.SECRET_PREFIX + "0123456789abcdef0123456789abcdef";
        assertEquals(secret.substring(0, 12), OpenAppCredential.prefixOf(secret));
        // 太短的值原样返回，不能抛也不能补零——那会让前缀与实际值不一致
        assertEquals("short", OpenAppCredential.prefixOf("short"));
        assertEquals(null, OpenAppCredential.prefixOf(null));
    }

    private QuotaCheckVO check(int limit, int used, boolean unlimited) {
        return QuotaCheckVO.builder()
                .what("开放应用").limit(limit).used(used).unlimited(unlimited).build();
    }
}
