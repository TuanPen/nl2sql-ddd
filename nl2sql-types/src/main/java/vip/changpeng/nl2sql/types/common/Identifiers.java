package vip.changpeng.nl2sql.types.common;

import org.apache.commons.lang3.StringUtils;

import java.util.regex.Pattern;

/** 标识符校验：别名、结果列名、表名列名都必须是"不会被当成 SQL 片段"的形态。 */
public final class Identifiers {

    /** 安全标识符：字母/数字/下划线/中文，不以数字开头，长度 1~64 */
    private static final Pattern SAFE = Pattern.compile("^[A-Za-z\\u4e00-\\u9fa5_][A-Za-z0-9\\u4e00-\\u9fa5_]{0,63}$");

    /** 表名.列名 全限定形式；表名可带 schema 前缀，所以允许 2~3 段。 */
    private static final Pattern QUALIFIED = Pattern.compile(
            "^[A-Za-z_][A-Za-z0-9_]{0,63}(?:\\.[A-Za-z_][A-Za-z0-9_]{0,63}){1,2}$");

    private Identifiers() {
    }

    /** 是否为安全标识符；null / 空白一律不安全。 */
    public static boolean safe(String name) {
        return StringUtils.isNotBlank(name) && SAFE.matcher(name).matches();
    }

    /** 是否为「表名.列名」形式且各段都安全。 */
    public static boolean qualified(String name) {
        return StringUtils.isNotBlank(name) && QUALIFIED.matcher(name).matches();
    }

    /** 取表名部分。 */
    public static String tablePart(String qualifiedName) {
        if (StringUtils.isBlank(qualifiedName)) {
            return "";
        }
        int dot = qualifiedName.lastIndexOf('.');
        return dot <= 0 ? "" : qualifiedName.substring(0, dot);
    }

    /** 取列名部分（去掉表名前缀）。 */
    public static String columnPart(String qualifiedName) {
        if (StringUtils.isBlank(qualifiedName)) {
            return "";
        }
        int dot = qualifiedName.lastIndexOf('.');
        return dot < 0 ? qualifiedName : qualifiedName.substring(dot + 1);
    }
}
