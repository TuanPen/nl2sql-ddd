package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 后置算子校验：占比要有分组，环比同比要有时间维度。 */
@Service
@Order(50)
public class PostOpFilter implements IIrValidateFilter {

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        List<MetricRefVO> refs = context.getIr().getMetrics();
        Set<String> codes = refs.stream().map(MetricRefVO::getCode).collect(Collectors.toSet());

        for (int i = 0; i < refs.size(); i++) {
            MetricRefVO ref = refs.get(i);
            if (!ref.hasPost()) {
                continue;
            }
            String location = "metrics[" + i + "].post";
            PostOpEnumVO op = ref.getPost().opEnum();
            if (op == null) {
                context.error(location + ".op", "不支持的后置算子「" + ref.getPost().getOp() + "」",
                        "可用算子: " + PostOpEnumVO.allCodes());
                ref.setPost(null);
                continue;
            }

            String source = ref.getPost().getOf();
            if (StringUtils.isBlank(source) || !codes.contains(source)) {
                context.error(location + ".of", "后置算子的源指标「" + source + "」不在指标列表中",
                        "源指标必须同时出现在 metrics 里: " + codes);
                ref.setPost(null);
                continue;
            }

            if (op == PostOpEnumVO.RATIO_TO_TOTAL && context.getIr().getDimensions().isEmpty()) {
                context.error(location, "占比需要至少一个分组维度", "没有分组时占比恒为 100%");
            }
            if (op.needsOrdering() && !hasTimeDimension(context)) {
                context.error(location, op.getInfo() + "需要时间维度", "请先按天/月/年分组");
            }

            fillDerivedName(context, ref, source, op, location);
        }
    }

    /** 派生列名：模型常常不给，或者给成和源指标同名。 */
    private void fillDerivedName(IrValidateContext context, MetricRefVO ref, String source,
                                 PostOpEnumVO op, String location) {
        String name = StringUtils.trimToNull(ref.getCode());
        if (name == null || name.equals(source) || !Identifiers.safe(name)) {
            String generated = source + op.getSuffix();
            context.warn(location, "派生列名「" + StringUtils.defaultIfBlank(name, "") + "」不可用，已改为 " + generated,
                    null);
            ref.setCode(generated);
            return;
        }
        boolean duplicated = context.getIr().getMetrics().stream()
                .filter(other -> other != ref)
                .anyMatch(other -> name.equals(other.outputName()));
        if (duplicated) {
            String generated = source + op.getSuffix();
            context.warn(location, "派生列名「" + name + "」与其他列重名，已改为 " + generated, null);
            ref.setCode(generated);
        }
    }

    /** 首维是否带时间粒度（窗口的 ORDER BY 只能落在这一列上）。 */
    private boolean hasTimeDimension(IrValidateContext context) {
        List<DimensionVO> dimensions = context.getIr().getDimensions();
        return !dimensions.isEmpty() && dimensions.get(0).getGrain() != null;
    }
}
