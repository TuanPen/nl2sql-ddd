package vip.changpeng.nl2sql.domain.openapi.adapter.port;

/** 按应用限流： 每个应用一个独立令牌桶 。 */
public interface IRateLimitPort {

    /** 取一个令牌。 */
    long acquireMillis(long appId, int qps);
}
