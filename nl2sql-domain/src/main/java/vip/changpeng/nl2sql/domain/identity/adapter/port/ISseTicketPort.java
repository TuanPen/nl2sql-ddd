package vip.changpeng.nl2sql.domain.identity.adapter.port;

/** SSE 一次性票据。 */
public interface ISseTicketPort {

    /** 签发一张票。 */
    String issue(Long userId, Long tenantId);

    /** 消费一张票。 */
    java.util.Optional<Ticket> consume(String ticket);

    /** 解出来的票据内容。 */
    @lombok.Getter
    @lombok.Builder
    class Ticket {

        private final Long userId;

        private final Long tenantId;
    }
}
