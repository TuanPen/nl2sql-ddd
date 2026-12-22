package vip.changpeng.nl2sql.types.common;

import java.util.Locale;
import java.util.regex.Pattern;

/** 指标表达式归一化：判断两个聚合表达式是不是"同一个"。 */
public final class MetaExprNormalizer {

    private static final Pattern SPACES = Pattern.compile("\\s+");

    /** 括号与逗号两侧的空白，语义上无影响，但会拆散键 */
    private static final Pattern BRACKET_SPACES = Pattern.compile("\\s*([(),])\\s*");

    private MetaExprNormalizer() {
    }

    public static String normalize(String expr) {
        if (expr == null) {
            return "";
        }
        String collapsed = SPACES.matcher(expr.trim()).replaceAll(" ").toLowerCase(Locale.ROOT);
        return BRACKET_SPACES.matcher(collapsed).replaceAll("$1");
    }
}
