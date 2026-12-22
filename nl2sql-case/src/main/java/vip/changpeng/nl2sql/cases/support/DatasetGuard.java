package vip.changpeng.nl2sql.cases.support;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

/** 取数据集并判越权——管理台每个写用例的第一步。 */
@Component
public class DatasetGuard {

    private static final Logger log = LoggerFactory.getLogger(DatasetGuard.class);

    private final IDatasetRepository datasetRepository;

    public DatasetGuard(IDatasetRepository datasetRepository) {
        this.datasetRepository = datasetRepository;
    }

    public DatasetEntity require(String datasetCode, Long actingTenantId) {
        String code = StringUtils.trimToNull(datasetCode);
        if (code == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "缺少数据集编码 datasetCode", "在 query 参数里带上 datasetCode");
        }

        DatasetEntity dataset = datasetRepository.findByCode(code);
        if (dataset == null || dataset.getTenantId() == null || !dataset.usable()) {
            throw new AppException(MetaErrorStageEnumVO.DATASET.getCode(),
                    "数据集不存在或已停用：" + code);
        }
        if (!dataset.actableBy(actingTenantId)) {
            log.warn("越权访问数据集: dataset={} owner={} acting={}", code, dataset.getTenantId(),
                    TenantConstants.actingAs(actingTenantId));
            throw new AppException(MetaErrorStageEnumVO.DATASET.getCode(),
                    "数据集不存在或已停用：" + code);
        }
        return dataset;
    }
}
