package vip.changpeng.nl2sql.domain.retrieval.model.valobj;

import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 召回结果：这次问句要看哪几张表、命中哪些指标与列，以及"凭什么"。 */
@Getter
public class RecallResultVO {

    /** 参与本次查询的表，按可信度降序 */
    private final List<String> tables;

    /** 全部命中（表 / 列 / 指标），按得分降序 */
    private final List<RecallHitVO> hits;

    /** 向量通道是否真的用上了（索引版本不一致或被关掉时为 false） */
    private final boolean vectorUsed;

    /** 当前 embedding 模式；进 debug 响应，排查"召回全是噪声"时第一眼看它 */
    private final String vectorMode;

    /** 一个都没命中，退化成"取前几张可查表" */
    private final boolean fallback;

    /** 命中表数量超过阈值，判定为范围太宽 */
    private final boolean scopeTooWide;

    /** 召回是否可信：关键词命中过，或向量最高分达到置信门槛。 */
    private final boolean confidence;

    /** 过程说明（人话），进 SSE stage 与日志 */
    private final List<String> notes;

    public RecallResultVO(List<String> tables, List<RecallHitVO> hits, boolean vectorUsed,
                          String vectorMode, boolean fallback, boolean scopeTooWide,
                          boolean confidence, List<String> notes) {
        this.tables = tables == null ? List.of() : List.copyOf(tables);
        this.hits = hits == null ? List.of() : List.copyOf(hits);
        this.vectorUsed = vectorUsed;
        this.vectorMode = vectorMode;
        this.fallback = fallback;
        this.scopeTooWide = scopeTooWide;
        this.confidence = confidence;
        this.notes = notes == null ? List.of() : List.copyOf(notes);
    }

    public static RecallResultVO empty(String vectorMode, String note) {
        return new RecallResultVO(List.of(), List.of(), false, vectorMode, true, false, false,
                note == null ? List.of() : List.of(note));
    }

    /** 命中的指标 code（按得分降序，去重） */
    public List<String> metricCodes() {
        Set<String> codes = new LinkedHashSet<>();
        hits.stream()
                .filter(hit -> ChunkTypeEnumVO.METRIC == hit.getChunkType())
                .forEach(hit -> codes.add(hit.getRefKey()));
        return List.copyOf(codes);
    }

    /** 命中的列（表.列） */
    public List<String> columnRefs() {
        Set<String> refs = new LinkedHashSet<>();
        hits.stream()
                .filter(hit -> ChunkTypeEnumVO.COLUMN == hit.getChunkType())
                .forEach(hit -> refs.add(hit.getRefKey()));
        return List.copyOf(refs);
    }

    public List<String> notes() {
        return new ArrayList<>(notes);
    }

    public boolean emptyResult() {
        return tables.isEmpty();
    }
}
