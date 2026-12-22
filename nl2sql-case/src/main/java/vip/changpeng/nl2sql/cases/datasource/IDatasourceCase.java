package vip.changpeng.nl2sql.cases.datasource;

import vip.changpeng.nl2sql.api.dto.admin.ConnectionProbeResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceProbeDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceViewDTO;

import java.util.List;

/** 数据源管理用例。 */
public interface IDatasourceCase {

    /** 清单：含已停用。 */
    List<DatasourceViewDTO> list(Long actingTenantId);

    DatasourceViewDTO detail(String code, Long actingTenantId);

    DatasourceViewDTO create(Long actingTenantId, DatasourceSaveDTO dto);

    /** 更新；password 为空表示不改密码（见 DatasourceSaveDTO） */
    DatasourceViewDTO update(String code, Long actingTenantId, DatasourceSaveDTO dto);

    /** 停用。 */
    DatasourceViewDTO disable(String code, Long actingTenantId);

    /** 用请求体里的一组参数试连， 不落库 。 */
    ConnectionProbeResultDTO probe(DatasourceProbeDTO dto);

    /** 用库里已存的配置试连（密码由服务端解密）。 */
    ConnectionProbeResultDTO probeStored(String code, Long actingTenantId);
}
