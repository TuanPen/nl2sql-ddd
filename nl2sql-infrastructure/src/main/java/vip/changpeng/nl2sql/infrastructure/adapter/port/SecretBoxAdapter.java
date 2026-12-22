package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.ISecretPort;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;

/** 凭据加解密端口实现：把 SecretBox 包一层。 */
@Component
public class SecretBoxAdapter implements ISecretPort {

    private final SecretBox secretBox;

    public SecretBoxAdapter(SecretBox secretBox) {
        this.secretBox = secretBox;
    }

    @Override
    public String encrypt(String plain) {
        return secretBox.encrypt(plain);
    }

    @Override
    public int currentVersion() {
        return secretBox.currentVersion();
    }
}
