package vip.changpeng.nl2sql.cases.openapi.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiAskRequestDTO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiAskCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;

import java.util.List;

/** 开放平台问答防腐层的实现。 */
@Service
public class OpenApiAskCaseImpl implements IOpenApiAskCase {

    @Override
    public AskRequestDTO prepare(OpenApiAskRequestDTO dto, OpenApiPrincipalVO principal,
                                 boolean userAvailable) {
        if (principal == null) {
            // 正常链路上过滤器已验过令牌。
            throw OpenApiException.unauthorized("缺少有效的 access_token",
                    "请在 Authorization 头带上 Bearer 令牌；若已带上仍失败，请联系平台（带 X-Request-Id）");
        }
        String question = dto == null ? null : StringUtils.trimToNull(dto.getQuestion());
        if (question == null) {
            throw OpenApiException.invalidRequest("问句不能为空",
                    "请把问题写在 question 里（同步接口放 JSON body，流式接口放 ?question=）");
        }

        String bound = principal.getDatasetCode();
        String given = dto == null ? null : StringUtils.trimToNull(dto.getDatasetCode());
        if (given != null && !given.equals(bound)) {
            // 不静默忽略：对接方会以为自己传的域生效了，然后调半天发现数据没变
            throw OpenApiException.invalidRequest("datasetCode 与令牌绑定的域不一致",
                    "域随令牌下发，请求里不能指定。当前应用绑定的是 " + bound
                            + "，请去掉该参数；要查别的域需另建应用");
        }

        AskRequestDTO request = new AskRequestDTO();
        // 强制覆盖：令牌是域的唯一来源，不让入参有任何机会进主链路
        request.setDatasetCode(bound);
        request.setQuestion(question);
        request.setAppId(principal.getAppId());
        request.setUserRef(principal.getUserRef());
        // ★ 调用方身份取 应用归属的租户 ，不是任何登录用户：开放平台这条链上 没有"用户"，只有"应用"。
        request.setActorTenantId(principal.getTenantId());
        request.setActorSuperAdmin(false);
        request.setConfirmed(dto.getConfirmed());
        request.setClarifyRound(dto.getClarifyRound());
        request.setUserAvailable(userAvailable);

        // ★ tenantId 故意不设。
        return request;
    }

    @Override
    public AskResponseDTO sanitize(AskResponseDTO data, java.util.Set<String> visibleColumns) {
        if (data == null) {
            return null;
        }
        // 先按应用白名单裁列，再做字段白名单重建。
        AskResponseDTO trimmed = trimColumns(data, visibleColumns);
        return AskResponseDTO.builder()
                .question(trimmed.getQuestion())
                .status(trimmed.getStatus())
                .statusText(trimmed.getStatusText())
                .channel(trimmed.getChannel())
                .answer(trimmed.getAnswer())
                .columns(trimmed.getColumns())
                .labels(trimmed.getLabels())
                .rows(trimmed.getRows())
                .rowCount(trimmed.getRowCount())
                .truncated(trimmed.isTruncated())
                .maskedColumns(trimmed.getMaskedColumns())
                .clarify(trimmed.getClarify())
                .clarifying(trimmed.isClarifying())
                .cacheHit(trimmed.isCacheHit())
                .elapsedMs(trimmed.getElapsedMs())
                .queryLogId(trimmed.getQueryLogId())
                // 图表三件套：不含物理表名/列名，只是"哪几列是数值、该画什么图、 时间范围是哪两天"。
                .metricCols(trimmed.getMetricCols())
                .vizHint(trimmed.getVizHint())
                .timeRangeText(trimmed.getTimeRangeText())
                // 刻意不带：sql（物理表结构）、debug（token / 语义指纹 / 向量模式）、 notes（内部过程说明）、assumptions（可能含物理列名）。
                .build();
    }

    /** 按应用白名单裁列。 */
    private AskResponseDTO trimColumns(AskResponseDTO data, java.util.Set<String> visibleColumns) {
        if (visibleColumns == null || visibleColumns.isEmpty()) {
            return data;
        }
        java.util.List<String> columns = data.getColumns() == null ? java.util.List.of() : data.getColumns();
        if (columns.isEmpty()) {
            // 没有结果列（拒答/澄清/空结果）：没什么可裁的，原样返回
            return data;
        }
        java.util.Map<String, String> labels = data.getLabels() == null
                ? java.util.Map.of() : data.getLabels();

        // 保留列的原始下标，顺序沿用服务端下发的列序（不能用白名单的顺序： 结果列的顺序是 SELECT 顺序，业务上有意义，重排会让"第一列"变成另一列）
        java.util.List<Integer> keep = new java.util.ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            String col = columns.get(i);
            String label = labels.get(col);
            if (visibleColumns.contains(col) || (label != null && visibleColumns.contains(label))) {
                keep.add(i);
            }
        }
        if (keep.isEmpty()) {
            // 白名单和结果列一个都没对上：给空结果而不是"全给"。
            return data.toBuilder()
                    .columns(java.util.List.of())
                    .labels(java.util.Map.of())
                    .rows(java.util.List.of())
                    .rowCount(0)
                    .metricCols(java.util.List.of())
                    .build();
        }
        if (keep.size() == columns.size()) {
            return data;   // 全保留：不做无谓的拷贝
        }

        java.util.List<String> newColumns = keep.stream().map(columns::get).toList();
        // labels 的形态是 {原始别名 → 中文表头}，而 columns 里存的可能已经是中文。
        java.util.Map<String, String> newLabels = new java.util.LinkedHashMap<>();
        labels.forEach((k, v) -> {
            if (newColumns.contains(k) || newColumns.contains(v)) {
                newLabels.put(k, v);
            }
        });
        java.util.List<java.util.List<Object>> newRows = new java.util.ArrayList<>();
        for (List<Object> row : data.getRows() == null ? List.<List<Object>>of() : data.getRows()) {
            List<Object> r = new java.util.ArrayList<>(keep.size());
            for (Integer idx : keep) {
                // 行可能比列短（后端异常时）：补 null 而不是跳过， 跳过会让这一行少一个值，前端又要错位
                r.add(idx < row.size() ? row.get(idx) : null);
            }
            newRows.add(r);
        }
        // metricCols 也要裁：留着被裁掉的列名，前端会去找一个不存在的列， 画出来的图是空的，而控制台还可能报 "column not found"
        java.util.List<String> newMetricCols = (data.getMetricCols() == null ? List.<String>of() : data.getMetricCols())
                .stream().filter(newColumns::contains).toList();

        return data.toBuilder()
                .columns(newColumns)
                .labels(newLabels)
                .rows(newRows)
                .rowCount(newRows.size())
                .metricCols(newMetricCols)
                .build();
    }
}
