package vip.changpeng.nl2sql.cases.support;

import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.regex.Pattern;

/** 编码类字段的格式校验（数据源编码、数据集编码）。 */
public final class CodeFormat {

    /** 首字符必须是字母或数字，其余允许下划线、点、连字符 */
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{1,63}$");

    private static final String HINT = "只允许字母、数字与 _ . - ，2~64 位，且不能以符号开头（编码会进 URL 路径与命名空间）";

    private CodeFormat() {
    }

    /** 校验并去掉首尾空白。 */
    public static String require(String raw, String field) {
        String code = StringUtils.trimToNull(raw);
        if (code == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少" + field, HINT);
        }
        if (!CODE.matcher(code).matches()) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), field + "格式不合法：" + code, HINT);
        }
        return code;
    }
}
