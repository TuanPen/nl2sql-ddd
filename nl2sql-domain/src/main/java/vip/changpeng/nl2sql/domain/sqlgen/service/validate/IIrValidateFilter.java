package vip.changpeng.nl2sql.domain.sqlgen.service.validate;

/** IR 校验责任链的一环。 */
public interface IIrValidateFilter {

    /** 执行本环校验。 */
    void filter(IrValidateContext context);
}
