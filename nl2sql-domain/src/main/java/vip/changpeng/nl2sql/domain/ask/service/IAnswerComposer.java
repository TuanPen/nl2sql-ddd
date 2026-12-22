package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerVO;

/** 把结果集写成一句人话，并给表头配中文名。 */
public interface IAnswerComposer {

    /** 合成答案。 */
    AnswerVO compose(AnswerRequestVO request);
}
