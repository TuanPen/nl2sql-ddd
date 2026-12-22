package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** 挖掘样本行（query_log 的三列投影）。 */
@Data
public class MiningSamplePO {

    private String question;

    private String sqlText;

    /** 生成通道；库里可能为 NULL（加列之前的历史行） */
    private String channel;
}
