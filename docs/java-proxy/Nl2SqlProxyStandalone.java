import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 问一问第三方服务端代理参考实现（纯 JDK 版，零依赖）：在服务端持有 client_secret。 */
public class Nl2SqlProxyStandalone {

    /** 平台地址（末尾不带斜杠） */
    private static String baseUrl = "http://localhost:8091";
    private static String clientId = "";
    private static String clientSecret = "";
    private static int port = 3002;

    /** 令牌缓存。 */
    private static String cachedToken = null;
    private static long cachedExpireAt = 0L;
    private static final Object TOKEN_LOCK = new Object();

    public static void main(String[] args) throws Exception {
        if (args.length >= 3) {
            baseUrl = args[0].replaceAll("/+$", "");
            clientId = args[1];
            clientSecret = args[2];
        } else {
            baseUrl = env("NL2SQL_BASE", baseUrl).replaceAll("/+$", "");
            clientId = env("NL2SQL_CLIENT_ID", "");
            clientSecret = env("NL2SQL_CLIENT_SECRET", "");
        }
        if (args.length >= 4) {
            port = Integer.parseInt(args[3]);
        } else {
            port = Integer.parseInt(env("PORT", String.valueOf(port)));
        }
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            System.err.println("缺少 client_id / client_secret");
            System.exit(1);
        }

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/nl2sql", Nl2SqlProxyStandalone::handle);
        // SSE 是长连接，默认的串行 executor 会把并发提问排成队 —— 必须给线程池
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(16));
        server.start();

        System.out.println("[nl2sql-proxy] listening on http://localhost:" + port + "/api/nl2sql");
        System.out.println("[nl2sql-proxy] upstream = " + baseUrl + "  client_id = " + clientId);
    }

    private static String env(String k, String def) {
        String v = System.getenv(k);
        return v == null || v.isEmpty() ? def : v;
    }

    private static void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String rest = path.substring("/api/nl2sql".length());
            String method = ex.getRequestMethod();

            // 代理自己也要放跨域：第三方页面和代理可能不同源
            ex.getResponseHeaders().add("Access-Control-Allow-Origin",
                    header(ex, "Origin", "*"));
            ex.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type, X-User-Ref");
            ex.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");

            if ("OPTIONS".equalsIgnoreCase(method)) {
                ex.sendResponseHeaders(204, -1);
                return;
            }

            if ("/profile".equals(rest)) {
                forward(ex, "/openapi/v1/profile", "GET", null, null);
            } else if ("/ask/stream".equals(rest)) {
                String q = queryParam(ex, "q");
                if (q == null) q = queryParam(ex, "question");
                if (q == null) q = "";
                forward(ex, "/openapi/v1/ask/stream?question="
                        + URLEncoder.encode(q, StandardCharsets.UTF_8), "GET", null, null);
            } else if ("/feedback".equals(rest) && "POST".equalsIgnoreCase(method)) {
                byte[] body = readAll(ex.getRequestBody());
                forward(ex, "/openapi/v1/feedback", "POST", body, "application/json");
            } else {
                json(ex, 404, "{\"error\":\"not_found\",\"path\":\"" + rest + "\"}");
            }
        } catch (Exception e) {
            try {
                json(ex, 502, "{\"error\":\"proxy_failed\",\"message\":\""
                        + e.getMessage().replace("\"", "'") + "\"}");
            } catch (Exception ignored) {
                // 响应可能已经开始写了，此时无法再改状态码，只能断开
            }
        } finally {
            ex.close();
        }
    }

    /** 转发到平台。 */
    private static void forward(HttpExchange ex, String targetPath, String method,
                                byte[] postBody, String contentType) throws IOException {
        String token = token();
        URL url = new URL(baseUrl + targetPath);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(3000);
            // SSE 是长连接：读超时给足 120s，与平台的 stream timeout 对齐
            conn.setReadTimeout(120_000);
            conn.setRequestProperty("Authorization", "Bearer " + token);

            // ★ 用户标识透传。
            String userRef = currentUserRef(ex);
            if (userRef != null && !userRef.isEmpty()) {
                conn.setRequestProperty("X-User-Ref", userRef);
            }

            String accept = header(ex, "Accept", null);
            conn.setRequestProperty("Accept",
                    accept != null ? accept : (postBody == null ? "text/event-stream" : "application/json"));

            if (postBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type",
                        contentType != null ? contentType : "application/json");
                conn.setFixedLengthStreamingMode(postBody.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(postBody);
                }
            }

            int status = conn.getResponseCode();
            String ct = conn.getHeaderField("Content-Type");
            boolean isSse = ct != null && ct.contains("text/event-stream");

            // 逐条回写上游响应头（跳过 Transfer-Encoding / Content-Length， 长度由我们自己重新决定；Content-Encoding 也跳过，避免双重压缩）
            for (String name : new String[]{"Content-Type", "Cache-Control", "Connection"}) {
                String v = conn.getHeaderField(name);
                if (v != null) ex.getResponseHeaders().set(name, v);
            }
            if (isSse) {
                // 让 nginx 别攒缓冲：不加这个头，前面所有 flush 都会被 nginx 吞掉
                ex.getResponseHeaders().set("X-Accel-Buffering", "no");
            }

            InputStream in;
            try {
                in = conn.getInputStream();
            } catch (IOException e) {
                in = conn.getErrorStream();
                if (in == null) throw e;
            }

            // sendResponseHeaders(code, 0) → chunked，适合流式； 非流式给 -1 也可以，但这里统一用 0 让两者行为一致
            ex.sendResponseHeaders(status, 0);

            OutputStream out = ex.getResponseBody();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                // ★ 每个块都 flush。
                out.flush();
            }
            in.close();
            out.flush();
        } finally {
            conn.disconnect();
        }
    }

    /** 换 token（带缓存）。 */
    private static String token() throws IOException {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < cachedExpireAt) {
            return cachedToken;
        }
        synchronized (TOKEN_LOCK) {
            now = System.currentTimeMillis();
            if (cachedToken != null && now < cachedExpireAt) {
                return cachedToken;
            }
            String body = "grant_type=client_credentials"
                    + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                    + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);

            HttpURLConnection conn = (HttpURLConnection)
                    new URL(baseUrl + "/openapi/v1/oauth/token").openConnection();
            try {
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(10_000);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(b.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(b);
                }
                int status = conn.getResponseCode();
                String text = new String(readAll(conn.getInputStream()), StandardCharsets.UTF_8);
                if (status != 200) {
                    throw new IOException("换令牌失败 " + status + " " + text);
                }
                String accessToken = jsonString(text, "access_token");
                long ttl = jsonNumber(text, "expires_in", 7200);
                if (accessToken == null || accessToken.isEmpty()) {
                    throw new IOException("令牌响应里没有 access_token: " + text);
                }
                cachedToken = accessToken;
                cachedExpireAt = System.currentTimeMillis()
                        + Math.max(60, ttl - 60) * 1000;
                return cachedToken;
            } finally {
                conn.disconnect();
            }
        }
    }

    // ──────────────────── ★ 接入时必改的方法 ────────────────────

    /** 取当前终端用户标识，透传给平台作为 X-User-Ref。 */
    private static String currentUserRef(HttpExchange ex) {
        // ↓↓↓ 换成你们的登录态取法 ↓↓↓
        String userRef = header(ex, "X-User-Ref", null);
        // ↑↑↑ 换成你们的登录态取法 ↑↑↑
        return userRef;
    }

    // ──────────────────────────── 小工具 ────────────────────────────

    private static String header(HttpExchange ex, String name, String def) {
        String v = ex.getRequestHeaders().getFirst(name);
        return v == null ? def : v;
    }

    /** 取 query 参数。 */
    private static String queryParam(HttpExchange ex, String name) {
        String q = ex.getRequestURI().getRawQuery();
        if (q == null) return null;
        for (String pair : q.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0 && pair.substring(0, i).equals(name)) {
                String raw = pair.substring(i + 1);
                try {
                    return java.net.URLDecoder.decode(raw, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    return raw;
                }
            }
        }
        return null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static void json(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    /** 极简 JSON 取值：只为读 access_token / expires_in，不引 JSON 库 */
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

    private static long jsonNumber(String json, String key, long def) {
        String needle = "\"" + key + "\"";
        int k = json.indexOf(needle);
        if (k < 0) return def;
        int colon = json.indexOf(':', k + needle.length());
        if (colon < 0) return def;
        int i = colon + 1;
        while (i < json.length() && !Character.isDigit(json.charAt(i))) i++;
        int j = i;
        while (j < json.length() && Character.isDigit(json.charAt(j))) j++;
        try {
            return Long.parseLong(json.substring(i, j));
        } catch (Exception e) {
            return def;
        }
    }
}
