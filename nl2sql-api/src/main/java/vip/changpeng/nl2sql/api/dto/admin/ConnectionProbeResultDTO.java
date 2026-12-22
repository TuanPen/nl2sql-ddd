package vip.changpeng.nl2sql.api.dto.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/** 试连结果。 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ConnectionProbeResultDTO {

    private boolean ok;

    /** 连接建立到关闭的耗时；失败时是"失败得多快"，可用于区分认证失败与网络不通 */
    private long elapsedMillis;

    /** 如 PostgreSQL 16.4；失败时为空 */
    private String product;

    /** 驱动名与版本；用来排除"驱动太老不认这个库" */
    private String driverVersion;

    /** 失败原因（已脱敏）；成功时为空 */
    private String error;
}
