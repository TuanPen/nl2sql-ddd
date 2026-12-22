package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 数据库方言。 */
@Getter
@AllArgsConstructor
public enum SqlDialectEnumVO {

    PG("PG", "PostgreSQL"),
    MYSQL("MYSQL", "MySQL");

    private final String code;
    private final String info;

    /** 解析方言编码。 */
    public static SqlDialectEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return PG;
        }
        String v = code.trim().toUpperCase(Locale.ROOT);
        return switch (v) {
            case "PG", "POSTGRES", "POSTGRESQL" -> PG;
            case "MYSQL", "MARIADB" -> MYSQL;
            default -> null;
        };
    }

    /** 从 JDBC URL 推断方言。 */
    public static SqlDialectEnumVO fromJdbcUrl(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        String v = url.trim().toLowerCase(Locale.ROOT);
        if (v.startsWith("jdbc:postgresql:")) {
            return PG;
        }
        if (v.startsWith("jdbc:mysql:") || v.startsWith("jdbc:mariadb:")) {
            return MYSQL;
        }
        return null;
    }

    public static String allCodes() {
        return Arrays.stream(values()).map(SqlDialectEnumVO::getCode).toList().toString();
    }
}
