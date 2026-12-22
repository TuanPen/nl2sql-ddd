package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO;

/** 编排过程中的进度回调。 */
@FunctionalInterface
public interface IAskProgressListener {

    /** 上报一个阶段。 */
    void onStage(AskProgressVO progress);

    /** 不关心进度时的默认实现：一次性 HTTP 接口、单测、将来的批量评测都用它 */
    IAskProgressListener NONE = progress -> {
    };
}
