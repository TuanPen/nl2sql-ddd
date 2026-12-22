package vip.changpeng.nl2sql.cases.dataset;

import vip.changpeng.nl2sql.api.dto.admin.DatasetSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetViewDTO;

import java.util.List;

/** 数据集管理用例（增删改查）。 */
public interface IDatasetCase {

    /** 清单：含已停用。 */
    List<DatasetViewDTO> list(Long actingTenantId);

    DatasetViewDTO detail(String code, Long actingTenantId);

    DatasetViewDTO create(Long actingTenantId, DatasetSaveDTO dto);

    /** 更新名称、所属数据源、状态；编码不可改 */
    DatasetViewDTO update(String code, Long actingTenantId, DatasetSaveDTO dto);

    DatasetViewDTO disable(String code, Long actingTenantId);
}
