package vip.changpeng.nl2sql.domain.meta.service.impl;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaValidateService;
import vip.changpeng.nl2sql.domain.meta.service.validate.IMetaValidateFilter;

import java.util.List;

/** 元数据自检：按 @Order 依次执行过滤器，收集全部问题。 */
@Service
public class MetaValidateServiceImpl implements IMetaValidateService {

    @Resource
    private List<IMetaValidateFilter> filters;

    @Override
    public MetaValidateResultVO validate(SemanticModelAggregate model) {
        if (model == null) {
            return new MetaValidateResultVO(null);
        }
        MetaValidateResultVO result = new MetaValidateResultVO(model.getDatasetCode());
        for (IMetaValidateFilter filter : filters) {
            filter.validate(model, result);
        }
        return result;
    }
}
