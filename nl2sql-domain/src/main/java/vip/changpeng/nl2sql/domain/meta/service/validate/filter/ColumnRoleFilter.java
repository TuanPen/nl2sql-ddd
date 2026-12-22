package vip.changpeng.nl2sql.domain.meta.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.service.validate.IMetaValidateFilter;

import java.util.Map;

/** 列级自检：角色、业务名、枚举字典。 */
@Service
@Order(20)
public class ColumnRoleFilter implements IMetaValidateFilter {

    @Override
    public void validate(SemanticModelAggregate model, MetaValidateResultVO result) {
        for (MetaTableEntity table : model.getTables()) {
            for (MetaColumnEntity column : table.getColumns()) {
                String target = "column:" + column.qualifiedName();

                if (column.getRole() == null) {
                    result.add(MetaValidateIssueVO.error(target, "缺少列角色（ID/FK/MEASURE/DIM/ENUM/TIME）"));
                    continue;
                }
                if (StringUtils.isBlank(column.getBizName())) {
                    result.add(MetaValidateIssueVO.error(target, "缺少业务名，用户无法用中文指代该列"));
                }
                if (ColumnRoleEnumVO.ENUM == column.getRole()) {
                    Map<String, String> options = column.getOptions();
                    if (options == null || options.isEmpty()) {
                        result.add(MetaValidateIssueVO.warn(target, "枚举列未配置字典，入参无法翻译为编码"));
                    }
                }
            }
        }
    }
}
