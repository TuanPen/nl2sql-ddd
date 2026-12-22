package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 创建 / 重置密钥的响应： 明文 clientSecret 只在这里出现一次 。 */
@Data
@Builder
public class OpenAppSecretDTO {

    private Long id;

    private String name;

    private String clientId;

    /** 明文密钥。 */
    private String clientSecret;
}
