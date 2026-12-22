package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Builder;
import lombok.Data;

/** GET /openapi/v1/ping 的响应：连通性与身份回显。 */
@Data
@Builder
public class OpenApiPingDTO {

    /** 固定 ok */
    private String status;

    private String appName;

    private long tenantId;

    private String datasetCode;

    /** 服务端时间（epoch 毫秒）。 */
    private long serverTime;
}
