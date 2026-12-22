package vip.changpeng.nl2sql.domain.meta.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.validate.IMetaValidateFilter;

/** 关系自检：两端表与两端列必须存在。 */
@Service
@Order(40)
public class RelationEndpointFilter implements IMetaValidateFilter {

    @Override
    public void validate(SemanticModelAggregate model, MetaValidateResultVO result) {
        for (MetaRelationEntity relation : model.getRelations()) {
            String target = "relation:" + relation.edgeText();

            checkEndpoint(model, result, target, relation.getLeftTable(), relation.getLeftColumn(), "左端");
            checkEndpoint(model, result, target, relation.getRightTable(), relation.getRightColumn(), "右端");

            if (StringUtils.equals(relation.getLeftTable(), relation.getRightTable())) {
                result.add(MetaValidateIssueVO.warn(target, "自关联，确认是层级表还是配置错误"));
            }
        }
    }

    private void checkEndpoint(SemanticModelAggregate model, MetaValidateResultVO result,
                               String target, String tableName, String columnName, String side) {
        if (StringUtils.isBlank(tableName) || StringUtils.isBlank(columnName)) {
            result.add(MetaValidateIssueVO.error(target, side + "缺少表名或列名"));
            return;
        }
        if (model.findTable(tableName).isEmpty()) {
            result.add(MetaValidateIssueVO.error(target, side + "表不存在：" + tableName));
            return;
        }
        if (model.findColumn(tableName, columnName).isEmpty()) {
            result.add(MetaValidateIssueVO.error(target,
                    side + "列不存在：" + tableName + "." + columnName));
        }
    }
}
