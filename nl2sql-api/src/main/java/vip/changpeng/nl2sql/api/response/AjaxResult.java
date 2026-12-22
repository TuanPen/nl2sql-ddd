package vip.changpeng.nl2sql.api.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 成功响应的信封：{@code {code, msg, data}}。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AjaxResult<T> implements Serializable {

    private static final long serialVersionUID = 7000723935764546321L;

    /** 成功码：与 HTTP 200 同源，前端按数字比较 */
    public static final int CODE_SUCCESS = 200;

    /** 成功时的固定文案，前端不解读它 */
    public static final String MSG_SUCCESS = "操作成功";

    private int code;

    private String msg;

    private T data;

    public static <T> AjaxResult<T> success(T data) {
        return AjaxResult.<T>builder()
                .code(CODE_SUCCESS)
                .msg(MSG_SUCCESS)
                .data(data)
                .build();
    }

    /** 带自定义文案的成功响应。 */
    public static <T> AjaxResult<T> success(T data, String msg) {
        return AjaxResult.<T>builder()
                .code(CODE_SUCCESS)
                .msg(msg)
                .data(data)
                .build();
    }

    public boolean succeeded() {
        return code == CODE_SUCCESS;
    }
}
