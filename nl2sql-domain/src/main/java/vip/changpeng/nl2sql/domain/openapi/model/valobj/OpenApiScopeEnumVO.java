package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 开放平台的 scope 词表。 */
@Getter
@AllArgsConstructor
public enum OpenApiScopeEnumVO {

    /** 这个端点不校验 scope。 */
    NONE("", "无需权限"),

    /** 同步问答 POST /ask */
    ASK_QUERY("ask:query", "同步问答"),

    /** 流式问答 GET /ask/stream */
    ASK_STREAM("ask:stream", "流式问答"),

    /** 写反馈 POST /feedback */
    FEEDBACK_WRITE("feedback:write", "提交反馈"),

    /** 读用量 GET /stats/usage */
    STATS_READ("stats:read", "读取用量");

    private final String code;

    private final String info;

    /** 词表全序（不含 NONE）。 */
    public static List<OpenApiScopeEnumVO> granted() {
        List<OpenApiScopeEnumVO> out = new ArrayList<>();
        for (OpenApiScopeEnumVO value : values()) {
            if (value != NONE) {
                out.add(value);
            }
        }
        return out;
    }

    /** 严格解析，不认识返回 null（不返回 NONE：NONE 的含义是"不需要权限"，不是"不认识"） */
    public static OpenApiScopeEnumVO of(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (OpenApiScopeEnumVO value : values()) {
            if (value != NONE && value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }

    /** 把 "ask:query ask:stream" 解析成集合。 */
    public static Set<String> parse(String spaceSeparated) {
        Set<String> out = new LinkedHashSet<>();
        if (StringUtils.isBlank(spaceSeparated)) {
            return out;
        }
        for (String s : spaceSeparated.trim().split("\\s+")) {
            if (StringUtils.isNotBlank(s)) {
                out.add(s.trim());
            }
        }
        return out;
    }

    /** 反向：集合拼成空格分隔串。 */
    public static String join(Collection<String> scopes) {
        if (scopes == null || scopes.isEmpty()) {
            return "";
        }
        List<String> ordered = new ArrayList<>();
        for (OpenApiScopeEnumVO known : granted()) {
            if (scopes.contains(known.getCode())) {
                ordered.add(known.getCode());
            }
        }
        for (String s : scopes) {
            if (StringUtils.isNotBlank(s) && of(s) == null && !ordered.contains(s.trim())) {
                ordered.add(s.trim());
            }
        }
        return String.join(" ", ordered);
    }

    /** 库里存的值里有没有词表外的项。 */
    public static List<String> unknown(String spaceSeparated) {
        List<String> out = new ArrayList<>();
        for (String s : parse(spaceSeparated)) {
            if (of(s) == null) {
                out.add(s);
            }
        }
        return out;
    }
}
