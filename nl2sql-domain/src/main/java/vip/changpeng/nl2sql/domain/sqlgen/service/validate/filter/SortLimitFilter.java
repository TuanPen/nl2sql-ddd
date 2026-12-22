package vip.changpeng.nl2sql.domain.sqlgen.service.validate.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.OrderDirectionEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QuestionSignalEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.common.SqlgenConstants;

import java.util.List;

/** 排序与行数上限。 */
@Service
@Order(90)
public class SortLimitFilter implements IIrValidateFilter {

    private static final String LOCATION_ORDER = "orderBy";
    private static final String LOCATION_LIMIT = "limit";

    @Override
    public void filter(IrValidateContext context) {
        if (context.abandoned()) {
            return;
        }
        validateOrder(context);
        inferSortKey(context);
        validateLimit(context);
    }

    private void validateOrder(IrValidateContext context) {
        String orderBy = StringUtils.trimToNull(context.getIr().getOrderBy());
        if (orderBy == null) {
            return;
        }
        OrderDirectionEnumVO direction = OrderDirectionEnumVO.getByCode(orderBy);
        if (direction == null) {
            context.warn(LOCATION_ORDER, "不支持的排序方向「" + orderBy + "」，已改为降序",
                    "可用方向: " + OrderDirectionEnumVO.allCodes());
            context.getIr().setOrderBy(OrderDirectionEnumVO.DESC.getCode());
            return;
        }
        context.getIr().setOrderBy(direction.getCode());
    }

    /** 推断排序键：有排行词→按指标排，有走势词→按时间排。 */
    private void inferSortKey(IrValidateContext context) {
        if (!hasTimeDimension(context)) {
            if (context.getIr().timeSorted()) {
                context.warn("sortByTime", "没有时间粒度维度，时间排序无效，已取消", null);
                context.getIr().setSortByTime(false);
            }
            return;
        }
        String question = context.getQuestion();
        boolean ranking = QuestionSignalEnumVO.RANKING.matches(question);
        boolean trend = QuestionSignalEnumVO.TREND.matches(question);
        if (ranking == trend) {
            return;
        }
        context.getIr().setSortByTime(trend);
        context.log(trend ? "按问句判定为时间序列，按时间维度排序" : "按问句判定为排行，按指标值排序");
    }

    private void validateLimit(IrValidateContext context) {
        Integer limit = context.getIr().getLimit();
        if (limit == null) {
            return;
        }
        if (limit <= 0) {
            context.error(LOCATION_LIMIT, "返回行数必须大于 0，实际 " + limit, null);
            context.getIr().setLimit(null);
            return;
        }
        if (limit > SqlgenConstants.MAX_LIMIT) {
            context.warn(LOCATION_LIMIT, "返回行数 " + limit + " 超过上限，已裁剪为 "
                    + SqlgenConstants.MAX_LIMIT, null);
            context.getIr().setLimit(SqlgenConstants.MAX_LIMIT);
        }
    }

    private boolean hasTimeDimension(IrValidateContext context) {
        List<DimensionVO> dimensions = context.getIr().getDimensions();
        return !dimensions.isEmpty() && dimensions.get(0).getGrain() != null;
    }
}
