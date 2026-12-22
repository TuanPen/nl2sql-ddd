package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMatchVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;

import java.util.List;
import java.util.Optional;

/** 指标解析：code 必须能在语义层落地。 */
@Service
@Order(10)
public class MetricResolveFilter implements IIrValidateFilter {

    /** 提示里最多列出的可用指标数，列全了会把 prompt 与提示框都撑爆 */
    private static final int MAX_HINT_METRICS = 10;

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        if (context.getModel() == null || context.getModel().isEmpty()) {
            context.error("dataset", "语义层为空，无法解析指标", "请先在管理台完成数据源与元数据的抽取");
            context.abandon();
            return;
        }

        List<MetricRefVO> refs = context.getIr().getMetrics();
        if (refs.isEmpty()) {
            context.log("列表模式：没有指标，仅输出维度取值");
            return;
        }

        for (int i = 0; i < refs.size(); i++) {
            resolveOne(context, refs.get(i), i);
        }
    }

    /** 单个指标解析。 */
    private void resolveOne(IrValidateContext context, MetricRefVO ref, int index) {
        String location = "metrics[" + index + "]";
        String code = StringUtils.trimToNull(ref.getCode());
        if (code == null) {
            context.error(location, "指标 code 为空", null);
            return;
        }
        ref.setCode(code);

        if (ref.ratio()) {
            context.log("比例列 " + code + " 由 " + ref.getRatioOf() + " 计算");
            return;
        }
        if (ref.hasPost()) {
            context.log("派生列 " + code + " 来自 " + ref.getPost().getOf() + " 的 "
                    + ref.getPost().getOp());
            return;
        }

        Optional<MetaMetricEntity> direct = context.getModel().findMetric(code);
        if (direct.isPresent()) {
            return;
        }

        MetricMatchVO match = context.getModel().resolveMetricByTerm(code);
        if (match.isAmbiguous()) {
            context.error(location, "指标「" + code + "」对应多个口径相同优先级的指标",
                    "请从中选一个: " + match.candidateNames());
            return;
        }
        if (match.isMatched()) {
            String resolved = match.matchedMetric().orElseThrow().getCode();
            context.log("指标「" + code + "」解析为 " + resolved);
            ref.setCode(resolved);
            return;
        }

        context.error(location, "指标「" + code + "」不在语义层中", availableMetricsHint(context));
    }

    private String availableMetricsHint(IrValidateContext context) {
        List<String> codes = context.getModel().getMetrics().stream()
                .map(MetaMetricEntity::getCode)
                .limit(MAX_HINT_METRICS)
                .toList();
        return codes.isEmpty() ? "当前数据集没有配置指标" : "可用指标: " + codes;
    }
}
