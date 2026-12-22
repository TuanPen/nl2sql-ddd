package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.TermBatchAckDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermBatchRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermViewDTO;

import java.util.List;

/** 业务词典用例（meta_term）：口语说法 → 元数据对象。 */
public interface ITermCase {

    /** 列出某数据集的词条，按词长降序（长词优先，与召回扩展的顺序一致） */
    List<TermViewDTO> list(String datasetCode, Long actingTenantId);

    /** 新增或按自然键覆盖一条。 */
    TermViewDTO save(String datasetCode, Long actingTenantId, TermRequestDTO request);

    /** 批量导入：整批校验、整批写入，任一行不合法则一行都不写 */
    TermBatchAckDTO saveBatch(String datasetCode, Long actingTenantId, TermBatchRequestDTO batch);

    /** 物理删除一条。 */
    int delete(String datasetCode, Long actingTenantId, long id);
}
