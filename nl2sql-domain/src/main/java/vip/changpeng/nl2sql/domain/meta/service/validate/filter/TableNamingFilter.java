package vip.changpeng.nl2sql.domain.meta.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.validate.IMetaValidateFilter;

/** 表级自检：业务名、粒度、是否至少有一列。 */
@Service
@Order(10)
public class TableNamingFilter implements IMetaValidateFilter {

    @Override
    public void validate(SemanticModelAggregate model, MetaValidateResultVO result) {
        for (MetaTableEntity table : model.getTables()) {
            String target = "table:" + table.getName();

            if (StringUtils.isBlank(table.getBizName())) {
                result.add(MetaValidateIssueVO.error(target, "缺少业务名，召回只能用物理表名"));
            }
            if (StringUtils.isBlank(table.getGrain())) {
                result.add(MetaValidateIssueVO.warn(target, "缺少粒度说明（一行代表什么），聚合口径可能对不上"));
            }
            if (table.getColumns() == null || table.getColumns().isEmpty()) {
                result.add(MetaValidateIssueVO.error(target, "没有任何列，无法参与生成"));
            }
        }
    }
}
