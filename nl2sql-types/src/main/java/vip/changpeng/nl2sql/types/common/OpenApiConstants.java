package vip.changpeng.nl2sql.types.common;

/** 开放平台的协议常量与默认文案。 */
public final class OpenApiConstants {

    /** 对外开放路径前缀。 */
    public static final String PATH_PREFIX = "/openapi/";

    /** 换令牌与吊销不需要 Bearer（用 client_id + secret），但仍过过滤器以拿到 X-Request-Id */
    public static final String OAUTH_PREFIX = "/openapi/v1/oauth/";

    /** 对外排障句柄。 */
    public static final String HEADER_REQUEST_ID = "X-Request-Id";

    /** 闲置剩余秒数（滑动过期）。 */
    public static final String HEADER_EXPIRES_IN = "X-Token-Expires-In";

    /** 绝对剩余秒数。 */
    public static final String HEADER_ABSOLUTE_LEFT = "X-Token-Absolute-Left";

    /** 终端用户标识。 */
    public static final String HEADER_USER_REF = "X-User-Ref";

    /** 浮窗默认标题 */
    public static final String DEFAULT_UI_TITLE = "问一问";

    /** 浮窗默认欢迎语 */
    public static final String DEFAULT_UI_WELCOME = "你可以用一句话问业务数据，例如「上个月华东区的销售额是多少」";

    /** 浮窗默认输入提示 */
    public static final String DEFAULT_UI_PLACEHOLDER = "输入你的问题…";

    private OpenApiConstants() {
    }
}
