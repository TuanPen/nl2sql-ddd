package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

/** 试连请求体：一组还没落库的连接参数。 */
@Data
public class DatasourceProbeDTO {

    /** 连接串；方言由前缀推断，必须是 jdbc:postgresql: / jdbc:mysql: 之一 */
    private String jdbcUrl;

    private String username;

    /** 明文密码，只在本次请求内存在；不落库、不回显、不进日志 */
    private String password;
}
