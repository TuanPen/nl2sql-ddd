package com.example.nl2sql;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** 问一问第三方服务端代理参考实现（Spring Boot 版）：在服务端持有 client_secret。 */
@RestController
@RequestMapping("/api/nl2sql")
public class Nl2SqlProxyController {

    private static final Logger log = LoggerFactory.getLogger(Nl2SqlProxyController.class);

    /** 平台地址，例如 https://nl2sql.your-company.com（末尾不带斜杠） */
    @Value("${nl2sql.base-url}")
    private String baseUrl;

    @Value("${nl2sql.client-id}")
    private String clientId;

    @Value("${nl2sql.client-secret}")
    private String clientSecret;

    private HttpClient http;

    /** 令牌缓存。 */
    private volatile String cachedToken;
    private volatile long cachedExpireAt;

    @PostConstruct
    void init() {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                // SSE 是长连接，读超时要给足；与平台 stream timeout 对齐
                .build();
    }

    // ─────────────────────── 三个路径 ───────────────────────

    @GetMapping("/profile")
    public void profile(HttpServletRequest req, HttpServletResponse res) throws IOException {
        proxy(req, res, "/openapi/v1/profile", "GET", null);
    }

    /** 流式问答。 */
    @GetMapping("/ask/stream")
    public void askStream(@RequestParam(name = "q", required = false) String q,
                          @RequestParam(name = "question", required = false) String question,
                          HttpServletRequest req, HttpServletResponse res) throws IOException {
        String text = q != null ? q : (question != null ? question : "");
        proxy(req, res, "/openapi/v1/ask/stream?question="
                + URLEncoder.encode(text, StandardCharsets.UTF_8), "GET", null);
    }

    @PostMapping("/feedback")
    public void feedback(@RequestBody(required = false) String body,
                         HttpServletRequest req, HttpServletResponse res) throws IOException {
        proxy(req, res, "/openapi/v1/feedback", "POST", body);
    }

    // ─────────────────────── ★ 接入时必改的方法 ───────────────────────

    /** 取当前终端用户的标识，透传给平台作为 X-User-Ref。 */
    private String currentUserRef(HttpServletRequest req) {
        // ↓↓↓ 换成你们的登录态取法 ↓↓↓
        String userRef = req.getHeader("X-User-Ref");
        // ↑↑↑ 换成你们的登录态取法 ↑↑↑

        if (userRef == null || userRef.isEmpty()) {
            // 每个请求都打会刷屏，这里靠 debug 级别降噪；接入期建议临时调到 info 观察
            if (log.isDebugEnabled()) {
                log.debug("X-User-Ref 为空：用量统计将无法归属到具体用户。"
                        + "若这是生产环境，请改 currentUserRef() 从登录会话取值");
            }
        }
        return userRef;
    }

    // ─────────────────────── 核心转发 ───────────────────────

    private void proxy(HttpServletRequest req, HttpServletResponse res,
                       String targetPath, String method, String body) throws IOException {

        String token;
        try {
            token = acquireToken();
        } catch (Exception e) {
            log.error("换令牌失败", e);
            writeJson(res, 502, "{\"error\":\"proxy_token_failed\",\"message\":\""
                    + escape(e.getMessage()) + "\"}");
            return;
        }

        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + targetPath))
                .timeout(Duration.ofSeconds(120));   // SSE 长连接

        if ("POST".equals(method)) {
            b.POST(HttpRequest.BodyPublishers.ofString(
                    body == null ? "" : body, StandardCharsets.UTF_8));
            b.header("Content-Type", req.getContentType() != null
                    ? req.getContentType() : "application/json");
        } else {
            b.GET();
        }
        b.header("Authorization", "Bearer " + token);
        b.header("Accept", "GET".equals(method) ? "text/event-stream" : "application/json");

        // ★ 用户标识透传。
        String userRef = currentUserRef(req);
        if (userRef != null && !userRef.isEmpty()) {
            b.header("X-User-Ref", userRef);
        }

        HttpResponse<InputStream> up;
        try {
            up = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (Exception e) {
            log.error("转发失败 path={}", targetPath, e);
            writeJson(res, 502, "{\"error\":\"proxy_upstream_failed\",\"message\":\""
                    + escape(e.getMessage()) + "\"}");
            return;
        }

        String ct = up.headers().firstValue("Content-Type").orElse("");
        boolean isSse = ct.contains("text/event-stream");

        res.setStatus(up.statusCode());
        if (!ct.isEmpty()) {
            res.setContentType(ct);
        }
        if (isSse) {
            // 让 nginx 别攒缓冲。
            res.setHeader("X-Accel-Buffering", "no");
            res.setHeader("Cache-Control", "no-cache");
        }

        // 逐块透传 + flush
        try (InputStream in = up.body(); OutputStream out = res.getOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                out.flush();          // ★ 每个块都 flush，少这一句实时感全没
            }
            out.flush();
        }
    }

    /** 换 token（带缓存 + 双检锁）。 */
    private String acquireToken() throws Exception {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < cachedExpireAt) {
            return cachedToken;
        }
        synchronized (this) {
            now = System.currentTimeMillis();
            if (cachedToken != null && now < cachedExpireAt) {
                return cachedToken;
            }
            String form = "grant_type=client_credentials"
                    + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                    + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/openapi/v1/oauth/token"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                throw new IOException("换令牌失败 " + r.statusCode() + " " + r.body());
            }
            Map<String, Object> json = simpleJson(r.body());
            String token = (String) json.get("access_token");
            if (token == null || token.isEmpty()) {
                throw new IOException("响应里没有 access_token: " + r.body());
            }
            long ttl = 7200L;
            Object exp = json.get("expires_in");
            if (exp instanceof Number) {
                ttl = ((Number) exp).longValue();
            }
            cachedToken = token;
            cachedExpireAt = System.currentTimeMillis() + Math.max(60, ttl - 60) * 1000;
            return token;
        }
    }

    // ─────────────────────── 小工具 ───────────────────────

    private static void writeJson(HttpServletResponse res, int status, String body)
            throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE + ";charset=UTF-8");
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        res.setContentLength(b.length);
        res.getOutputStream().write(b);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\"", "'").replace("\n", " ");
    }

    /** 极简 JSON 解析：只读 access_token / expires_in 两个字段。 */
    private static Map<String, Object> simpleJson(String json) {
        Map<String, Object> m = new LinkedHashMap<>();
        String token = jsonString(json, "access_token");
        if (token != null) m.put("access_token", token);
        Long exp = jsonNumber(json, "expires_in");
        if (exp != null) m.put("expires_in", exp);
        return m;
    }

    private static String jsonString(String json, String key) {
        String needle = "\"" + key + "\"";
        int k = json.indexOf(needle);
        if (k < 0) return null;
        int colon = json.indexOf(':', k + needle.length());
        if (colon < 0) return null;
        int q1 = json.indexOf('"', colon + 1);
        if (q1 < 0) return null;
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) return null;
        return json.substring(q1 + 1, q2);
    }

    private static Long jsonNumber(String json, String key) {
        String needle = "\"" + key + "\"";
        int k = json.indexOf(needle);
        if (k < 0) return null;
        int colon = json.indexOf(':', k + needle.length());
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && !Character.isDigit(json.charAt(i))) i++;
        int j = i;
        while (j < json.length() && Character.isDigit(json.charAt(j))) j++;
        try {
            return Long.parseLong(json.substring(i, j));
        } catch (Exception e) {
            return null;
        }
    }
}

/* ══════════════════════════════════════════════════════════════════════ application.yml 配置 ══════════ */
