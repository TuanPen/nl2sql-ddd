package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** SSE 一次性票据。 */
@Data
@Builder
public class SseTicketDTO {

    private String ticket;

    /** 有效期（秒）。 */
    private long expiresIn;
}
