package vip.changpeng.nl2sql.domain.openapi.adapter.port;

import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiTokenStateVO;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

/** 令牌状态的存储端口（Redis 的抽象）。 */
public interface ITokenStatePort {

    /** 写入状态并按 ttl 设过期 */
    void save(String tokenHash, OpenApiTokenStateVO state, long ttlSeconds);

    /** 读状态；不存在返回 empty（不是异常：令牌过期是正常路径） */
    Optional<OpenApiTokenStateVO> load(String tokenHash);

    void delete(String tokenHash);

    /** 记入该应用的在途令牌索引（供批量失效用） */
    void indexApp(long appId, String tokenHash, long ttlSeconds);

    void unindexApp(long appId, String tokenHash);

    /** 清空该应用的整份索引（批量失效后调用）。 */
    void clearAppIndex(long appId);

    /** 该应用索引里的全部摘要。 */
    Set<String> appTokenHashes(long appId);

    void deleteAll(Collection<String> tokenHashes);

    /** 剩余 TTL（秒）；-1 = 没有 TTL 或不存在 */
    long ttlSeconds(String tokenHash);

    /** 把 TTL 改成指定值（滑动续期用） */
    void expire(String tokenHash, long ttlSeconds);
}
