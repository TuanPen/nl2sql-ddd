package vip.changpeng.nl2sql.domain.datasource.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 一次连通性探测的结果。 */
@Getter
@Builder
public class ConnectionProbeVO {

    /** 是否连上 */
    private final boolean ok;

    /** 从发起连接到关闭连接的耗时；失败时是"失败得多快" */
    private final long elapsedMillis;

    /** 数据库产品与版本，如 PostgreSQL 16.4；失败时为 null */
    private final String product;

    /** 驱动版本；与 product 一起用于判断"驱动是否太老" */
    private final String driverVersion;

    /** 失败原因摘要。 */
    private final String error;

    public static ConnectionProbeVO success(long elapsedMillis, String product, String driverVersion) {
        return ConnectionProbeVO.builder()
                .ok(true)
                .elapsedMillis(elapsedMillis)
                .product(product)
                .driverVersion(driverVersion)
                .build();
    }

    public static ConnectionProbeVO failure(long elapsedMillis, String error) {
        return ConnectionProbeVO.builder()
                .ok(false)
                .elapsedMillis(elapsedMillis)
                .error(error)
                .build();
    }
}
