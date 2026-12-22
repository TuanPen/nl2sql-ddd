package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

/** 缓存现状的聚合结果（一条 SQL 算完四个数）。 */
@Data
public class PlanCacheStatsPO {

    private Integer total;

    /** 近 7 天用过（或刚写入）的条目 */
    private Integer active7d;

    private Integer active30d;

    /** 指纹与当前不一致的条目，即已作废但仍躺在表里的行 */
    private Integer stale;
}
