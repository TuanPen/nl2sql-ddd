package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;

/** client_secret 的 bcrypt 实现。 */
@Repository
public class BCryptSecretHashAdapter implements ISecretHashPort {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Override
    public String hash(String rawSecret) {
        return encoder.encode(rawSecret);
    }

    @Override
    public boolean matches(String rawSecret, String storedHash) {
        if (rawSecret == null || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        return encoder.matches(rawSecret, storedHash);
    }
}
