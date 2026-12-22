package vip.changpeng.nl2sql.domain.openapi.service.impl;

import lombok.Builder;
import lombok.Getter;

import java.security.SecureRandom;
import java.util.Locale;

/** 开放应用的客户端凭证生成：client_id 与 client_secret。 */
public final class OpenAppCredential {

    /** secret 明文前缀。 */
    public static final String SECRET_PREFIX = "sk_live_";

    /** client_id 前缀。 */
    public static final String CLIENT_PREFIX = "nl2sql_";

    /** prefix 列（VARCHAR(12)）保留的字符数，含 {@link #SECRET_PREFIX} 本身 */
    private static final int PREFIX_KEEP = 12;

    private static final SecureRandom RANDOM = new SecureRandom();

    private OpenAppCredential() {
    }

    /** 生成一套凭证。 */
    public static Issued issue() {
        String secret = SECRET_PREFIX + hex(16);
        return Issued.builder()
                .clientId(CLIENT_PREFIX + hex(4))
                // 截断点落在 hex 区域内，不会把前缀本身截掉——prefix 是用来"人眼认领"的， 只剩半截 "sk_live_9f2" 也还能认，但只剩 "sk_live_" 就毫无信息量
                .secret(secret)
                .secretPrefix(secret.substring(0, PREFIX_KEEP))
                .build();
    }

    /** 只重算前缀（重置密钥时用）。 */
    public static String prefixOf(String secret) {
        if (secret == null || secret.length() <= PREFIX_KEEP) {
            return secret;
        }
        return secret.substring(0, PREFIX_KEEP);
    }

    /** 小写 hex。 */
    private static String hex(int bytes) {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte b : buf) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    /** 一次生成的产物。 */
    @Getter
    @Builder
    public static class Issued {

        private final String clientId;

        /** 明文密钥。 */
        private final String secret;

        /** 可入库的前 12 位，只用于列表辨认 */
        private final String secretPrefix;
    }
}
