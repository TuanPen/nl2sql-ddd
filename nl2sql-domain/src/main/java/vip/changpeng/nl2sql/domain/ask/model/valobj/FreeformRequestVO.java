package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;

import java.util.List;

/** 一次通道 B 调用的输入。 */
@Getter
@Builder
public class FreeformRequestVO {

    /** 用户原话 */
    private final String question;

    /** 召回结果；B 的表与列范围由它决定 */
    private final RecallResultVO recall;

    /** 目标库方言；决定日期函数与分页写法 */
    @Builder.Default
    private final SqlDialectEnumVO dialect = SqlDialectEnumVO.PG;

    /** 目标库产品名（如 MySQL 8.0），只用于提示词里的事实陈述 */
    private final String dbProduct;

    /** 已确认的前提（整句）；首轮为空 */
    @Builder.Default
    private final List<String> confirmed = List.of();

    /** 已经问过几轮澄清；达到上限后本轮禁止再问 */
    @Builder.Default
    private final int clarifyRound = 0;

    /** 本次调用有没有用户可回答。 */
    @Builder.Default
    private final boolean userAvailable = true;

    public List<String> confirmedOrEmpty() {
        return confirmed == null ? List.of() : List.copyOf(confirmed);
    }
}
