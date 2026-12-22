package vip.changpeng.nl2sql.domain.sqlgen.service.impl;

import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IIrValidateFilter;
import vip.changpeng.nl2sql.domain.sqlgen.service.validate.IrValidateContext;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

import java.util.List;

/** IR 校验：按 @Order 依次执行过滤器，收集全部问题并保留修正后的 IR。 */
@Service
public class IrValidateServiceImpl implements IIrValidateService {

    private static final Logger log = LoggerFactory.getLogger(IrValidateServiceImpl.class);

    @Resource
    private List<IIrValidateFilter> filters;

    @Override
    public IrValidateResultVO validate(QueryIRVO raw, SemanticModelAggregate model, String question) {
        if (raw == null) {
            return new IrValidateResultVO(null, List.of("IR 为空，未执行校验"),
                    List.of(IrIssueVO.error("ir", "没有可执行的查询计划", "请补充指标或维度")));
        }

        IrValidateContext context = new IrValidateContext(raw, model, question);
        for (IIrValidateFilter filter : filters) {
            try {
                filter.filter(context);
            } catch (RuntimeException e) {
                // 单个过滤器异常不能吞掉整条链路：链路后面还有别的规则要报
                log.warn("IR 校验过滤器执行失败: {}", filter.getClass().getSimpleName(), e);
                context.error("filter", "校验规则 " + filter.getClass().getSimpleName() + " 执行失败", e.getMessage());
            }
        }

        QueryIRVO ir = context.abandoned() ? null : context.getIr();
        if (ir != null && context.blocked()) {
            // 有 ERROR 时不把半成品交给编译器：带着已知错误编译出来的 SQL 更难排查
            log.debug("IR 校验存在阻断问题，不返回可执行计划，问题数 {}",
                    context.getIssues().stream().filter(IrIssueVO::blocking).count());
        }
        return new IrValidateResultVO(ir, context.getLogs(), context.getIssues());
    }
}
