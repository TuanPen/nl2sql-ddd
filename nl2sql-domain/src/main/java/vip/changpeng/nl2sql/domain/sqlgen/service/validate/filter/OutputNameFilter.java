package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.util.ArrayList;
import java.util.List;

/** 输出列名唯一性与合法性。 */
@Service
@Order(70)
public class OutputNameFilter implements IIrValidateFilter {

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        List<String> seen = new ArrayList<>();
        List<MetricRefVO> refs = context.getIr().getMetrics();

        for (int i = 0; i < refs.size(); i++) {
            MetricRefVO ref = refs.get(i);
            String location = "metrics[" + i + "].alias";
            String alias = StringUtils.trimToNull(ref.getAlias());

            if (alias != null && !Identifiers.safe(alias)) {
                context.warn(location, "别名「" + alias + "」含非法字符，已改用指标编码显示",
                        "别名只允许字母、数字、下划线、中文");
                ref.setAlias(null);
            }
            String output = ref.outputName();
            if (seen.contains(output)) {
                context.warn(location, "输出列名「" + output + "」重复，已改用指标编码显示", null);
                ref.setAlias(null);
                output = ref.outputName();
            }
            if (seen.contains(output)) {
                context.error(location, "输出列名「" + output + "」仍然重复", "请为该指标指定不同别名");
                continue;
            }
            seen.add(output);
        }
    }
}
