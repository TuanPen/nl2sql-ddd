package vip.changpeng.nl2sql.domain.sqlgen.adapter.port;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;

/** 模型输出的 IR 解析端口。 */
public interface IIrParsePort {

    /** 解析模型输出。 */
    IrParseResultVO parse(String raw);
}
