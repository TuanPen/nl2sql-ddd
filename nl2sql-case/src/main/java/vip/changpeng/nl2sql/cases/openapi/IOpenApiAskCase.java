package vip.changpeng.nl2sql.cases.openapi;

import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiAskRequestDTO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;

/** 开放平台问答的 防腐层 ：把外部入参翻译成内部问答用例能吃的请求， 再把内部结果裁成对外可给的形状。 */
public interface IOpenApiAskCase {

    /** 校验域、注入身份、构造内部请求。 */
    AskRequestDTO prepare(OpenApiAskRequestDTO dto, OpenApiPrincipalVO principal,
                          boolean userAvailable);

    /** 对外结果白名单。 */
    AskResponseDTO sanitize(AskResponseDTO data, java.util.Set<String> visibleColumns);
}
