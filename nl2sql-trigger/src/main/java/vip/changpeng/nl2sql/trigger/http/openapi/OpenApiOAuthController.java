package vip.changpeng.nl2sql.trigger.http.openapi;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiOAuthErrorDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiTokenAckDTO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiOAuthCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** OAuth2 客户端凭证端点（RFC 6749 §4.4 / RFC 7009）。 */
@RestController
@RequestMapping("/openapi/v1/oauth")
public class OpenApiOAuthController {

    private final IOpenApiOAuthCase oauth;

    public OpenApiOAuthController(IOpenApiOAuthCase oauth) {
        this.oauth = oauth;
    }

    /** 换取 access_token。 */
    @RequireScope(OpenApiScopeEnumVO.NONE)
    @PostMapping("/token")
    public ResponseEntity<?> token(HttpServletRequest request) {
        try {
            ClientCredentials creds = credentials(request);
            if (creds == null) {
                return oauthError(HttpStatus.BAD_REQUEST, "invalid_request",
                        "Content-Type 必须是 application/x-www-form-urlencoded，"
                                + "并在 body 里带 grant_type/client_id/client_secret；"
                                + "也可以用 Authorization: Basic 传 client_id 与 client_secret");
            }
            String grantType = param(request, "grant_type");
            if (grantType == null || grantType.isBlank()) {
                return oauthError(HttpStatus.BAD_REQUEST, "invalid_request", "缺少 grant_type");
            }
            if (!"client_credentials".equals(grantType)) {
                // 用 invalid_request 而不是 unsupported_grant_type：只支持一种模式， 且与 docs/35 的错误表一致，对接方按文档写分支
                return oauthError(HttpStatus.BAD_REQUEST, "invalid_request",
                        "grant_type 只支持 client_credentials");
            }
            if (creds.clientId == null || creds.clientId.isBlank()) {
                return oauthError(HttpStatus.BAD_REQUEST, "invalid_request", "缺少 client_id");
            }

            OpenApiTokenAckDTO ack = oauth.issue(creds.clientId, creds.clientSecret, remoteAddr(request));
            return ResponseEntity.ok()
                    // 令牌响应是全平台最不该被任何中间层缓存的一个响应
                    .header("Cache-Control", "no-store")
                    .header("Pragma", "no-cache")
                    .body(ack);
        } catch (OpenApiException e) {
            return onDomainFailure(e);
        }
    }

    /** 主动吊销一张令牌（RFC 7009 §2.2）。 */
    @RequireScope(OpenApiScopeEnumVO.NONE)
    @PostMapping("/revoke")
    public ResponseEntity<?> revoke(HttpServletRequest request) {
        try {
            String token = param(request, "token");
            if (token == null || token.isBlank()) {
                return ResponseEntity.badRequest().build();
            }
            ClientCredentials creds = credentials(request);
            oauth.revoke(token, creds == null ? null : creds.clientId,
                    creds == null ? null : creds.clientSecret);
            return ResponseEntity.ok().build();
        } catch (OpenApiException e) {
            // 吊销失败不能回 200：调用方会以为令牌已经死了，而它还能用。
            return ResponseEntity.status(e.httpStatus()).build();
        }
    }

    // 领域异常 → RFC 信封

    /** 把领域异常映射成 RFC 6749 §5.2 的词表。 */
    private ResponseEntity<OpenApiOAuthErrorDTO> onDomainFailure(OpenApiException e) {
        String error;
        switch (e.getError()) {
            case INVALID_CLIENT -> error = "invalid_client";
            case TENANT_DISABLED -> error = "unauthorized_client";
            case UNAVAILABLE, RATE_LIMITED -> error = "temporarily_unavailable";
            case INVALID_REQUEST -> error = "invalid_request";
            case UNAUTHORIZED -> error = "invalid_client";
            default -> error = "server_error";
        }
        String description = e.getMessage();
        if (e.getHint() != null && !e.getHint().isBlank()) {
            description = description + "。" + e.getHint();
        }
        return oauthError(HttpStatus.valueOf(e.httpStatus()), error, description);
    }

    private ResponseEntity<OpenApiOAuthErrorDTO> oauthError(HttpStatus status, String error,
                                                            String description) {
        return ResponseEntity.status(status).body(OpenApiOAuthErrorDTO.builder()
                .error(error)
                .errorDescription(description)
                .build());
    }

    // 请求解析

    /** 解析出来的客户端凭证。 */
    private static final class ClientCredentials {

        private String clientId;

        private String clientSecret;
    }

    /** 取客户端凭证：优先 Authorization: Basic，退回表单参数。 */
    private ClientCredentials credentials(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        ClientCredentials creds = new ClientCredentials();
        if (header != null && header.regionMatches(true, 0, "Basic ", 0, 6)) {
            String raw = header.substring(6).trim();
            try {
                String decoded = new String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8);
                int colon = decoded.indexOf(':');
                if (colon < 0) {
                    return null;
                }
                // RFC 6749 §2.3.1：Basic 里的 id 与 secret 各自先做 form-urlencode 再 base64。
                creds.clientId = URLDecoder.decode(decoded.substring(0, colon), StandardCharsets.UTF_8);
                creds.clientSecret = URLDecoder.decode(decoded.substring(colon + 1), StandardCharsets.UTF_8);
                return creds;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        String contentType = request.getContentType();
        if (contentType == null
                || !contentType.toLowerCase().startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE)) {
            return null;
        }
        creds.clientId = param(request, "client_id");
        creds.clientSecret = param(request, "client_secret");
        return creds;
    }

    private String param(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        return v == null ? null : v.trim();
    }

    /** 对接方真实 IP。 */
    private String remoteAddr(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return request.getRemoteAddr();
    }
}
