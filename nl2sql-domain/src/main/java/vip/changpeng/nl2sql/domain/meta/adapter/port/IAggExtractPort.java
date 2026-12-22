package vip.changpeng.nl2sql.domain.meta.adapter.port;

import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;

/** 从一条 SQL 里抽出聚合结构。 */
public interface IAggExtractPort {

    /** （两种都不可挖掘，但统计上要分开计，所以不用空对象） */
    AggSampleVO extract(String sql);
}
