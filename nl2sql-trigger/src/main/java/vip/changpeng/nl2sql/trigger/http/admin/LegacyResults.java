package vip.changpeng.nl2sql.trigger.http.admin;

import java.util.LinkedHashMap;
import java.util.Map;

/** 若依基座端点的响应信封。 */
final class LegacyResults {

    private LegacyResults() {
    }

    /** 单对象成功：{@code {code:200, msg, data}} */
    static Map<String, Object> ok(Object data) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("msg", "操作成功");
        if (data != null) {
            out.put("data", data);
        }
        return out;
    }

    /** 纯成功回执：{@code {code:200, msg}} */
    static Map<String, Object> ok() {
        return ok(null);
    }

    /** 值放在 msg 里：{@code {code:200, msg:value}}。 */
    static Map<String, Object> okMsg(String msg) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("msg", msg == null ? "" : msg);
        return out;
    }

    /** 把字段摊到 顶层 ：{@code {code, msg, ...fields}}。 */
    static Map<String, Object> flat(Map<String, Object> fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("msg", "操作成功");
        if (fields != null) {
            out.putAll(fields);
        }
        return out;
    }

    /** 分页列表：把用例返回的 {@code {rows,total}} 摊到顶层。 */
    static Map<String, Object> table(Map<String, Object> page) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("msg", "查询成功");
        out.put("rows", page.getOrDefault("rows", java.util.List.of()));
        out.put("total", page.getOrDefault("total", 0L));
        return out;
    }
}
