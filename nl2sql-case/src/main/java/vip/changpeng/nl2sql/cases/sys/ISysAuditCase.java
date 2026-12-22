package vip.changpeng.nl2sql.cases.sys;

/** 基座的两类审计写入：登录日志（sys_logininfor）与操作日志（sys_oper_log）。 */
public interface ISysAuditCase {

    /** 记一条登录日志。 */
    void recordLogin(String userName, boolean success, String reason,
                     String ip, String userAgent, Long tenantId);

    /** 记一条操作日志。 */
    void recordOper(String title, int businessType, String method, String requestMethod,
                    String operName, String deptName, String url, String ip,
                    String param, int status, String errorMsg, long costMs, Long tenantId);
}
