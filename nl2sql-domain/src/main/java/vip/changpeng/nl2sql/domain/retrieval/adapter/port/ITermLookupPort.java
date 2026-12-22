package vip.changpeng.nl2sql.domain.retrieval.adapter.port;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/** 业务词典的 只读 端口：召回拿它把用户口语扩展成语义层里的规范叫法。 */
public interface ITermLookupPort {

    /** 某数据集下启用的词条，按词长降序（长词先匹配，避免短词抢先命中） */
    List<TermHit> enabled(String datasetCode);

    @Getter
    @Builder
    class TermHit {
        private final String term;
        private final String targetType;
        private final String targetRef;
    }
}
