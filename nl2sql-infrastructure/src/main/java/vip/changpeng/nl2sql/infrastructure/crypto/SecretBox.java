package vip.changpeng.nl2sql.infrastructure.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.infrastructure.config.SecretProperties;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/** 连接凭据的加解密（AES-256-GCM）。 */
public class SecretBox {

    private static final Logger log = LoggerFactory.getLogger(SecretBox.class);

    private static final String ALGORITHM = "AES";

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    /** GCM 推荐的 96 bit */
    private static final int IV_BYTES = 12;

    private static final int TAG_BITS = 128;

    /** 当前使用的密钥版本。 */
    private static final int CURRENT_VERSION = 1;

    /** 密钥长度只接受 16 / 32 字节：AES-128 / AES-256 */
    private static final int[] VALID_KEY_LENGTHS = {16, 32};

    private static final String VERSION_PREFIX = "v";

    private final SecretKey key;

    private final SecureRandom random = new SecureRandom();

    public SecretBox(SecretProperties properties) {
        this.key = new SecretKeySpec(resolveKey(properties == null ? null : properties.getKey()), ALGORITHM);
    }

    private byte[] resolveKey(String envKey) {
        if (envKey != null && !envKey.isBlank()) {
            byte[] raw = Base64.getDecoder().decode(envKey.trim());
            requireValidLength(raw, "NL2SQL_SECRET_KEY");
            log.info("凭据加密：主密钥来自配置/环境变量（{} 字节）", raw.length);
            return raw;
        }

        Path file = Path.of(System.getProperty("user.home"), ".nl2sql", "secret.key");
        try {
            if (Files.exists(file)) {
                String text = Files.readString(file, StandardCharsets.UTF_8).trim();
                byte[] raw = Base64.getDecoder().decode(text);
                requireValidLength(raw, file.toString());
                log.warn("凭据加密：主密钥来自本地文件 {}（生产请改用环境变量 NL2SQL_SECRET_KEY）", file);
                return raw;
            }
            byte[] generated = new byte[32];
            random.nextBytes(generated);
            Files.createDirectories(file.getParent());
            Files.writeString(file, Base64.getEncoder().encodeToString(generated), StandardCharsets.UTF_8);
            trySetOwnerOnly(file);
            log.warn("凭据加密：已生成新的主密钥并写入 {}。"
                    + "该文件丢失将导致所有连接密码无法解密，请务必备份；"
                    + "生产环境请改用环境变量 NL2SQL_SECRET_KEY", file);
            return generated;
        } catch (IOException e) {
            throw new IllegalStateException(
                    "无法读取/创建主密钥文件 " + file + "，请改设环境变量 NL2SQL_SECRET_KEY", e);
        }
    }

    private void requireValidLength(byte[] raw, String source) {
        for (int valid : VALID_KEY_LENGTHS) {
            if (raw.length == valid) {
                return;
            }
        }
        throw new IllegalStateException(source + " 长度非法：需要 base64 编码的 16 或 32 字节密钥，实际 "
                + raw.length + " 字节。生成命令：openssl rand -base64 32");
    }

    private void trySetOwnerOnly(Path file) {
        try {
            Files.setPosixFilePermissions(file,
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (Exception ignored) {
            // Windows 不支持 POSIX 权限，忽略；至少保证密钥不放在工作目录里
        }
    }

    /** 当前加密使用的密钥版本，与 {@link #encrypt} 写进密文前缀的那个数字同源。 */
    public int currentVersion() {
        return CURRENT_VERSION;
    }

    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return VERSION_PREFIX + CURRENT_VERSION + ":"
                    + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new IllegalStateException("凭据加密失败", e);
        }
    }

    /** 解密。 */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isBlank()) {
            return "";
        }
        String[] parts = cipherText.split(":");
        if (parts.length != 3) {
            throw new IllegalStateException("凭据密文格式非法（应为 v<ver>:<iv>:<cipher>）");
        }
        try {
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            byte[] encrypted = Base64.getDecoder().decode(parts[2]);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "凭据解密失败：主密钥与密文不匹配（keyVersion="
                            + parts[0].replace(VERSION_PREFIX, "") + "）。"
                            + "请确认 NL2SQL_SECRET_KEY 未更换，或重新录入该数据源密码", e);
        }
    }

    /** 供运维生成新密钥用 */
    public static String generateKey() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return Base64.getEncoder().encodeToString(raw);
    }
}
