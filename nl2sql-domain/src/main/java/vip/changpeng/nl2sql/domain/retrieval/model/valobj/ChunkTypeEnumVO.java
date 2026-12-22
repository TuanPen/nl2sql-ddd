package vip.changpeng.nl2sql.domain.retrieval.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 索引块类型。 */
@Getter
@AllArgsConstructor
public enum ChunkTypeEnumVO {

    TABLE("TABLE", "表"),
    COLUMN("COLUMN", "列"),
    METRIC("METRIC", "指标"),
    RELATION("RELATION", "关系");

    private final String code;
    private final String info;

    public static ChunkTypeEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String value = code.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.code.equals(value))
                .findFirst()
                .orElse(null);
    }
}
