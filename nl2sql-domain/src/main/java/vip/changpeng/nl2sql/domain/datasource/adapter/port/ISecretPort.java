package vip.changpeng.nl2sql.domain.datasource.adapter.port;

/** 连接凭据加解密端口。 */
public interface ISecretPort {

    /** 加密。 */
    String encrypt(String plain);

    /** 当前加密使用的密钥版本。 */
    int currentVersion();
}
