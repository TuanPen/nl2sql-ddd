package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.util.List;
import java.util.Optional;

/** 同粒度比例校验：分子分母必须都在指标列表里且粒度相同。 */
@Service
@Order(60)
public class RatioFilter implements IIrValidateFilter {

    private static final int RATIO_PART_COUNT = 2;

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        List<MetricRefVO> refs = context.getIr().getMetrics();

        for (int i = 0; i < refs.size(); i++) {
            MetricRefVO ref = refs.get(i);
            if (!ref.ratio()) {
                continue;
            }
            String location = "metrics[" + i + "].ratioOf";
            List<String> parts = ref.getRatioOf();
            if (parts.size() != RATIO_PART_COUNT) {
                context.error(location, "比例必须恰好给两个指标（分子、分母），实际 " + parts.size() + " 个", null);
                continue;
            }

            Optional<MetricRefVO> numerator = findByCode(refs, parts.get(0));
            Optional<MetricRefVO> denominator = findByCode(refs, parts.get(1));
            if (numerator.isEmpty() || denominator.isEmpty()) {
                context.error(location, "比例的分子或分母不在指标列表中",
                        "必须同时列出: " + parts + "，用户才能核对比例怎么算出来的");
                continue;
            }
            if (parts.get(0).equals(parts.get(1))) {
                context.error(location, "比例的分子与分母相同", null);
                continue;
            }
            if (denominator.get().ratio()) {
                context.error(location, "分母「" + parts.get(1) + "」本身是比例列", "比例的分母必须是可加的度量值");
                continue;
            }

            fillRatioName(context, ref, parts, location);
        }
    }

    private Optional<MetricRefVO> findByCode(List<MetricRefVO> refs, String code) {
        return refs.stream()
                .filter(item -> StringUtils.equals(item.getCode(), code))
                .findFirst();
    }

    /** 比例列名缺省时按 分子_by_分母 生成，避免多个比例列都叫空名或互相覆盖。 */
    private void fillRatioName(IrValidateContext context, MetricRefVO ref, List<String> parts, String location) {
        String name = StringUtils.trimToNull(ref.getCode());
        if (name != null && Identifiers.safe(name)) {
            return;
        }
        String generated = parts.get(0) + "_by_" + parts.get(1);
        context.warn(location, "比例列名不可用，已改为 " + generated, null);
        ref.setCode(generated);
    }
}
