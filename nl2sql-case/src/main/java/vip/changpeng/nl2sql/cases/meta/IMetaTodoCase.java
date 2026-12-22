package vip.changpeng.nl2sql.cases.meta;

import vip.changpeng.nl2sql.api.dto.admin.MetaTodoViewDTO;

/** 语义层体检用例（{@code GET /datasets/{code}/meta/todos}）。 */
public interface IMetaTodoCase {

    MetaTodoViewDTO todos(String datasetCode, Long actingTenantId);
}
