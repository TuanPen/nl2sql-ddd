package vip.changpeng.nl2sql.domain.datasource.adapter.port;

import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.ConnectionProbeVO;

/** 连通性探测端口：拿一组连接参数真连一次，连上就立刻关掉。 */
public interface IConnectionProbePort {

    /** 试连一次。 */
    ConnectionProbeVO probe(String jdbcUrl, String username, String password, int timeoutSeconds);

    /** 用 已存配置 试连：密码以密文形式传入，实现自己解密。 */
    ConnectionProbeVO probeStored(DatasourceEntity datasource, int timeoutSeconds);
}
