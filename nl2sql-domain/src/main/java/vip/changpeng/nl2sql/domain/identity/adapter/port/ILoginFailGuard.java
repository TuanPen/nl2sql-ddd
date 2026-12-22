package vip.changpeng.nl2sql.domain.identity.adapter.port;

import java.time.Duration;

/** 登录失败计数与锁定（Redis）。 */
public interface ILoginFailGuard {

    /** 允许的连续失败次数。 */
    int MAX_FAILURES = 5;

    /** 锁定时长。 */
    Duration LOCK_DURATION = Duration.ofMinutes(15);

    /** 记一次失败。 */
    long recordFailure(String userName);

    /** 当前是否已锁定。 */
    Duration lockedFor(String userName);

    /** 登录成功：清零。 */
    void clear(String userName);
}
