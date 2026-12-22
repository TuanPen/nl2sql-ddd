package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

import java.util.List;

/** 一次问答的输入。 */
@Getter
@Builder
public class AskRequestVO {

    /** 用户原话 */
    private final String question;

    /** 数据集编码。 */
    private final String datasetCode;

    /** 语义层快照，A 与 B 共用 */
    private final SemanticModelAggregate model;

    /** 业务数据源：方言、执行约束、连接都从这里取 */
    private final DatasourceEntity datasource;

    /** 生效租户，用于计划缓存 key；为空时回落到数据源的租户 */
    private final Long tenantId;

    /** 澄清轮次中用户已确认的选项（通道 B 用） */
    @Builder.Default
    private final List<String> confirmed = List.of();

    /** 已经问过几轮澄清 */
    @Builder.Default
    private final int clarifyRound = 0;

    /** 这次调用有没有"再问用户一句"的出口。 */
    @Builder.Default
    private final boolean userAvailable = true;

    /** 执行选项；为空时用默认（只读、超时、行数上限来自数据源） */
    private final QueryOptionsVO options;

    /** 只规划、不执行（preview 路径）。 */
    private final boolean planOnly;

    /** 跳过通道 A，强制由模型直写 SQL。 */
    @Builder.Default
    private final boolean forceFreeform = false;

    /** 用户改过的假设（确认卡上「改」→「按新假设重新生成」）。 */
    @Builder.Default
    private final List<AssumptionPatchVO> assumptionEdits = List.of();

    /** 调用方租户。 */
    private final Long actorTenantId;

    public QueryOptionsVO optionsOrDefault() {
        return options == null ? QueryOptionsVO.defaults() : options;
    }

    public List<String> confirmedOrEmpty() {
        return confirmed == null ? List.of() : List.copyOf(confirmed);
    }

    /** 改写的假设；没传时返回空列表，编排层不必判 null */
    public List<AssumptionPatchVO> assumptionEditsOrEmpty() {
        return assumptionEdits == null ? List.of() : List.copyOf(assumptionEdits);
    }

    /** 计划缓存用的租户：显式传入优先，否则取数据源的归属租户 */
    public Long effectiveTenantId() {
        return tenantId != null ? tenantId : (datasource == null ? null : datasource.getTenantId());
    }
}
