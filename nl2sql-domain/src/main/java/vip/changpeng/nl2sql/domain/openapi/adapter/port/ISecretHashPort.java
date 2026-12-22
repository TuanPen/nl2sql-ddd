package vip.changpeng.nl2sql.domain.openapi.adapter.port;

/** client_secret 的哈希与比对。 */
public interface ISecretHashPort {

    /** 生成哈希。 */
    String hash(String rawSecret);

    /** 比对。 */
    boolean matches(String rawSecret, String storedHash);
}
