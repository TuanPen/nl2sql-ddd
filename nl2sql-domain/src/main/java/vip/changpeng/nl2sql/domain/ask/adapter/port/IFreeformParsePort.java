package vip.changpeng.nl2sql.domain.ask.adapter.port;

import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformParseResultVO;

/** 通道 B 输出的解析端口。 */
public interface IFreeformParsePort {

    /** 解析。 */
    FreeformParseResultVO parse(String raw);
}
