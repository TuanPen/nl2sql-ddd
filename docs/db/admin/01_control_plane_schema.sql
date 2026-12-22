-- 控制面：数据源 / 数据集 / 示例（早期）

-- 数据源：连接凭据（密文）+ 池参数
CREATE TABLE IF NOT EXISTS datasource (
    id              BIGSERIAL PRIMARY KEY,
    code            TEXT NOT NULL,
    name            TEXT NOT NULL,
    jdbc_url        TEXT NOT NULL,
    username        TEXT NOT NULL,
    -- AES-256-GCM 密文，格式 v<keyVersion>:<base64(iv)>:<base64(cipher)>
    password_enc    TEXT NOT NULL,
    key_version     INT  NOT NULL DEFAULT 1,
    dialect         TEXT NOT NULL,
    -- 库自己报上来的身份：DatabaseMetaData 的 productName / productVersion，
    db_product      TEXT,
    db_version      TEXT,
    pool_max        INT  NOT NULL DEFAULT 5,
    conn_timeout_ms INT  NOT NULL DEFAULT 3000,
    idle_timeout_ms INT  NOT NULL DEFAULT 60000,
    max_lifetime_ms INT  NOT NULL DEFAULT 900000,
    query_timeout_s INT  NOT NULL DEFAULT 10,
    max_rows        INT  NOT NULL DEFAULT 1000,
    read_only       BOOLEAN NOT NULL DEFAULT TRUE,
    status          TEXT NOT NULL DEFAULT 'active',
    -- 每次变更 +1。
    revision        BIGINT NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_datasource_code ON datasource (code);

COMMENT ON TABLE  datasource IS '控制面-数据源';
COMMENT ON COLUMN datasource.id IS '自增主键';
COMMENT ON COLUMN datasource.code IS '数据源编码，全局唯一；管理接口与 dataset.datasource_id 通过它定位，改 code 等于换一个数据源';
COMMENT ON COLUMN datasource.name IS '展示名称，仅供管理页阅读，不参与任何逻辑判断';
COMMENT ON COLUMN datasource.jdbc_url IS 'JDBC 连接串。socketTimeout 等网络超时必须写在 URL 里——Hikari 的 connectionTimeout 只管取连接，拿不到半死连接后的语句会一直挂到 TCP 重传耗尽';
COMMENT ON COLUMN datasource.username IS '业务库账号，应只给 SELECT 权限；接入时由 ConnectionProbe 实际试写来验证，不信任 read_only 标记';
COMMENT ON COLUMN datasource.password_enc IS 'AES-256-GCM 密文，格式 v<keyVersion>:<base64(iv)>:<base64(cipher)>；绝不存明文，管理接口也绝不回显';
COMMENT ON COLUMN datasource.key_version IS '加密所用主密钥版本；解密时按此列选主密钥，为密码轮换预留（当前仅单密钥在跑）';
COMMENT ON COLUMN datasource.dialect IS '方言编码 PG / MYSQL，决定时间粒度表达式、标识符引号、LIMIT 写法与会话级超时语句；dataset 未指定时继承它';
COMMENT ON COLUMN datasource.db_product IS '接入自检时由 DatabaseMetaData#getDatabaseProductName 取得（如 MySQL / PostgreSQL）。给通道 B 的 prompt 用：模型据此决定写哪套函数';
COMMENT ON COLUMN datasource.db_version IS '接入自检时由 DatabaseMetaData#getDatabaseProductVersion 取得（如 8.0.36 / 16.2）。版本决定窗口函数、CTE 这类特性可不可用；为空表示建连时没探测成功，prompt 只报方言';
COMMENT ON COLUMN datasource.pool_max IS '该数据源的连接池上限；进程级另有 nl2sql.datasources.max-pools 限制池总数，两者取小';
COMMENT ON COLUMN datasource.conn_timeout_ms IS '取连接超时（毫秒）。池以 initializationFailTimeout=-1 懒建连，所以业务库宕机不影响启动，只影响取连接';
COMMENT ON COLUMN datasource.idle_timeout_ms IS '空闲连接回收时间（毫秒）';
COMMENT ON COLUMN datasource.max_lifetime_ms IS '连接最大存活时间（毫秒），防止长连接被中间件静默断开后变成半死连接';
COMMENT ON COLUMN datasource.query_timeout_s IS '单条查询超时（秒），同时下发到 Statement.setQueryTimeout 与会话级 statement_timeout / max_execution_time 双重兜底';
COMMENT ON COLUMN datasource.max_rows IS '单次返回行数上限，防止 SELECT * 把结果集堆到内存里撑爆';
COMMENT ON COLUMN datasource.read_only IS '期望该数据源为只读。仅是声明，真正的保证来自接入自检 + 数据面只读事务 + 库侧只读账号三层';
COMMENT ON COLUMN datasource.status IS 'active 才可被数据集使用；其余值等同于停用（不删数据、不删已建连接池，可随时恢复）';
COMMENT ON COLUMN datasource.revision IS '每次变更 +1，热加载靠它判断本地缓存是否过期；变更轮询端点也只读这一列，不拉全表';
COMMENT ON COLUMN datasource.created_at IS '创建时间';
COMMENT ON COLUMN datasource.updated_at IS '最近更新时间，每次 PUT 刷新';

COMMENT ON INDEX ux_datasource_code IS '数据源编码唯一索引：code 是管理接口与数据集引用的稳定标识';

-- 数据集：一个「可问数的集合」
CREATE TABLE IF NOT EXISTS dataset (
    code            TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    datasource_id   BIGINT NOT NULL REFERENCES datasource (id),
    -- 为空则继承 datasource.dialect
    dialect         TEXT,
    seed_package    TEXT,
    status          TEXT NOT NULL DEFAULT 'active',
    revision        BIGINT NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_dataset_datasource ON dataset (datasource_id);

COMMENT ON TABLE  dataset IS '控制面-数据集';
COMMENT ON COLUMN dataset.code IS '数据集编码，同时是主键；与 meta_*.dataset_id / schema_chunk.dataset_id / example.dataset_id 属同一命名空间（刻意不建外键，级联清理由服务层按顺序编排）';
COMMENT ON COLUMN dataset.name IS '展示名称，仅供管理页与前端选择器阅读';
COMMENT ON COLUMN dataset.datasource_id IS '所属数据源。一个数据源可承载多个数据集——改密码与改口径是频率、权限都不同的两种操作，故与 datasource 分表';
COMMENT ON COLUMN dataset.dialect IS '方言覆盖：为空则继承 datasource.dialect；非空则覆盖，用于同一实例上不同库方言不一致的情况';
COMMENT ON COLUMN dataset.seed_package IS '预留：classpath 下的种子目录（如 meta/order）。控制面接管后语义层以库为准，此列当前不再被消费，仅保留给迁移期回填';
COMMENT ON COLUMN dataset.status IS 'active 才可被 DatasetCatalog 解析；其余值等同于停用，查询会返回数据集不存在';
COMMENT ON COLUMN dataset.revision IS '变更计数，与 datasource.revision 一起构成热加载信号；改绑定或改方言后靠它触发连接池重建与缓存失效';
COMMENT ON COLUMN dataset.created_at IS '创建时间';
COMMENT ON COLUMN dataset.updated_at IS '最近更新时间，每次 PUT 刷新';

COMMENT ON INDEX ix_dataset_datasource IS '按数据源反查数据集：删除/停用数据源前需先确认没有数据集在引用';

-- 示例：few-shot 与前端推荐位合并
CREATE TABLE IF NOT EXISTS example (
    id          BIGSERIAL PRIMARY KEY,
    dataset_id  TEXT NOT NULL,
    kind        TEXT NOT NULL DEFAULT 'FEWSHOT',
    question    TEXT NOT NULL,
    metric      TEXT,
    tags        TEXT[],
    ir          JSONB,
    sql_text    TEXT,
    source      TEXT NOT NULL DEFAULT 'manual',
    source_log_id BIGINT,
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    ord         INT NOT NULL DEFAULT 0,
    revision    BIGINT NOT NULL DEFAULT 1,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_example_dataset_kind_question
    ON example (dataset_id, kind, question);
CREATE INDEX IF NOT EXISTS ix_example_dataset_kind
    ON example (dataset_id, kind) WHERE enabled;

COMMENT ON TABLE  example IS '控制面-示例库';
COMMENT ON COLUMN example.id IS '自增主键';
COMMENT ON COLUMN example.dataset_id IS '所属数据集；示例不跨域复用，运行期还会按语义层字段做一次过滤兜底';
COMMENT ON COLUMN example.kind IS 'FEWSHOT = 喂通道 A 的示例，必须有 ir；FEWSHOT_SQL = 喂通道 B 的示例，必须有 sql_text（B 的模型直接写 SQL，给它看 IR 用不上）；SUGGESTION = 前端推荐问句，两者都为空';
COMMENT ON COLUMN example.question IS '问句原文，也是 few-shot 在 prompt 里的呈现内容；同一数据集同一类型内唯一';
COMMENT ON COLUMN example.metric IS '主指标编码，可为空（列表型示例如「有哪些类目」没有单一指标）；非空时必须在 meta_metric 中存在，写入期校验';
COMMENT ON COLUMN example.tags IS '标签数组，用于按主题筛选与召回加权';
COMMENT ON COLUMN example.ir IS '标准 IR（JSONB）。不拆列是因为 QueryIR 会持续演进，拆列等于每加一个字段就改一次表；JSONB 还能反查「哪些示例引用了某个字段」。写入期会逐个校验 IR 里的表.列是否存在';
COMMENT ON COLUMN example.sql_text IS 'kind=FEWSHOT_SQL 时的 SQL 原文。与 ir 分列而不是塞进 JSONB：B 的示例教的是「这条 SQL 怎么写」，原样存下来才能原样拼进 prompt；写入期会过一遍通道 B 的安全网关，问句与代码都要能再次通过校验才允许入库';
COMMENT ON COLUMN example.source IS 'seed = 首次从 classpath 导入；manual = 人工新增；promoted = 从问答日志转来的 IR 示例；freeform = 从问答日志转来的 SQL 示例（通道 B 写的、人确认过有用）。跑评测时应排除 manual / promoted / freeform，否则「考题当例题」会让评测虚高且没有任何报错';
COMMENT ON COLUMN example.source_log_id IS '来源问答日志 id（source=promoted 时非空）。用于从示例下钻回原始问答，判断它"是不是真的答对了"；手工/seed 来源为空';
COMMENT ON COLUMN example.enabled IS '是否参与 prompt 拼装与推荐位；关闭等于下线但保留内容，可随时恢复';
COMMENT ON COLUMN example.ord IS '同数据集同类型内的展示顺序，同时决定 few-shot 拼进 prompt 的先后';
COMMENT ON COLUMN example.revision IS '变更计数；示例变更只需让本地缓存失效，不触发连接池重建';
COMMENT ON COLUMN example.created_at IS '创建时间';
COMMENT ON COLUMN example.updated_at IS '最近更新时间';

COMMENT ON INDEX ux_example_dataset_kind_question IS '同一数据集、同一类型内问句不重复，防止种子重复导入（idempotent 导入依赖它）';
COMMENT ON INDEX ix_example_dataset_kind IS '部分索引：只索引 enabled = TRUE 的行。列表查询永远过滤 enabled，把下线示例排除在索引外可减小体积';


-- 语义层元数据表：meta_table / meta_column / meta_metric / meta_relation

CREATE EXTENSION IF NOT EXISTS vector;

-- 1. 语义层：表
CREATE TABLE IF NOT EXISTS meta_table (
                                          id          BIGSERIAL PRIMARY KEY,
                                          dataset_id  TEXT NOT NULL DEFAULT 'default',    -- 所属数据集，多数据集隔离的根
                                          name        TEXT NOT NULL,                     -- 物理表名
                                          biz_name    TEXT NOT NULL,                     -- 业务名
                                          description TEXT,
                                          aliases     TEXT[] NOT NULL DEFAULT '{}',      -- 客服口语说法
                                          updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 表在侧栏的业务顺序。
ALTER TABLE meta_table ADD COLUMN IF NOT EXISTS ord INT NOT NULL DEFAULT 0;
COMMENT ON COLUMN meta_table.ord IS '表在管理台侧栏的业务顺序，由元数据编辑保存时下发；全为 0 时退化为按表名排序';

-- 2. 语义层：列
CREATE TABLE IF NOT EXISTS meta_column (
                                           id          BIGSERIAL PRIMARY KEY,
                                           dataset_id  TEXT NOT NULL DEFAULT 'default',
                                           table_name  TEXT NOT NULL,
                                           name        TEXT NOT NULL,
                                           biz_name    TEXT NOT NULL,
                                           data_type   TEXT NOT NULL,                     -- NUMBER / MONEY / DIM / ENUM / DATETIME
                                           role        TEXT NOT NULL,                     -- ID / FK / MEASURE / DIM / ENUM / TIME
                                           description TEXT,
                                           aliases     TEXT[] NOT NULL DEFAULT '{}',
                                           options     JSONB,                             -- {"1":"待付款","2":"已付款"}
                                           ord         INT NOT NULL DEFAULT 0
);

-- 3. 语义层：指标（口径的唯一定义处）
CREATE TABLE IF NOT EXISTS meta_metric (
                                           id          BIGSERIAL PRIMARY KEY,
                                           dataset_id  TEXT NOT NULL DEFAULT 'default',
                                           code        TEXT NOT NULL,
                                           biz_name    TEXT NOT NULL,
                                           expr        TEXT NOT NULL,                     -- SUM(t_order.amount)
                                           requires    TEXT[] NOT NULL DEFAULT '{}',      -- 依赖表，决定 FROM 起点
                                           base_filter TEXT,                              -- 口径：唯一允许原样进 SQL 的片段
                                           unit        TEXT,
                                           description TEXT,
                                           aliases     TEXT[] NOT NULL DEFAULT '{}',
                                           updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 老库补充列（CREATE TABLE IF NOT EXISTS 不会给已存在的表加列）
ALTER TABLE meta_metric ADD COLUMN IF NOT EXISTS default_time_col TEXT;
-- 列级改动时间：管理台改业务名/别名/字典后要能判断"向量索引是不是落后了"。
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
COMMENT ON COLUMN meta_column.updated_at IS '最近更新时间；管理台改业务名、别名、枚举字典后刷新，用于判断向量索引是否落后';

-- 列级"是否可查"。
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS queryable BOOLEAN;
COMMENT ON COLUMN meta_column.queryable IS '列级是否可查：false 表示审计/技术字段，不进 prompt 与索引；NULL 按 true 处理';

-- 4. 语义层：表关联（JOIN 路径由此推导，不让模型猜）
CREATE TABLE IF NOT EXISTS meta_relation (
                                             id           BIGSERIAL PRIMARY KEY,
                                             dataset_id   TEXT NOT NULL DEFAULT 'default',
                                             left_table   TEXT NOT NULL,
                                             left_column  TEXT NOT NULL,
                                             right_table  TEXT NOT NULL,
                                             right_column TEXT NOT NULL,
                                             rel_type     TEXT,
                                             description  TEXT
);

-- ux_meta_relation 的复合唯一索引在下方「多数据集迁移」段统一创建，
CREATE TABLE IF NOT EXISTS schema_chunk (
                                            id         BIGSERIAL PRIMARY KEY,
                                            dataset_id TEXT NOT NULL DEFAULT 'default',
                                            chunk_type TEXT NOT NULL,                      -- TABLE / COLUMN / METRIC
                                            ref_key    TEXT NOT NULL,                     -- t_order / t_order.amount / order_amount
                                            content    TEXT NOT NULL,                      -- 用于生成 embedding 的文本
                                            embedding  vector(1024),
                                            index_version TEXT,                            -- 建这批向量时的指纹，见 SchemaChunkIndexer#fingerprint
                                            updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- HNSW 余弦索引：pgvector >= 0.5。
CREATE INDEX IF NOT EXISTS idx_schema_chunk_embedding
    ON schema_chunk USING hnsw (embedding vector_cosine_ops);

COMMENT ON TABLE  schema_chunk IS '向量召回-语义分块';
COMMENT ON COLUMN schema_chunk.id IS '自增主键';
COMMENT ON COLUMN schema_chunk.dataset_id IS '所属数据集；召回只在本数据集内检索，避免跨库命中口径不同的同名表';
COMMENT ON COLUMN schema_chunk.chunk_type IS '分块类型：TABLE / COLUMN / METRIC，决定召回命中后往 prompt 里补哪一类信息';
COMMENT ON COLUMN schema_chunk.ref_key IS '指向的元数据键：表名（t_order）/ 表.列（t_order.amount）/ 指标 code（order_amount），与 chunk_type 一起唯一定位一条语义';
COMMENT ON COLUMN schema_chunk.content IS '送去生成 embedding 的文本（业务名 + 别名 + 描述）；改语义模型后必须重建，否则召回的是旧措辞';
COMMENT ON COLUMN schema_chunk.embedding IS '1024 维向量（DashScope text-embedding-v3）；为 NULL 表示该条不参与向量召回，只剩关键词召回';
COMMENT ON COLUMN schema_chunk.index_version IS '这批向量是用哪一版语义层 + 哪个向量后端算出来的（语义层版本|real/hash|维度 的摘要）；启动时一致就跳过重建';
COMMENT ON COLUMN schema_chunk.updated_at IS '最近重建时间';

COMMENT ON INDEX idx_schema_chunk_embedding IS 'HNSW 余弦距离索引，支撑 ORDER BY embedding <=> ? 的近似最近邻检索；重建索引时同样依赖它，删表级联清理后仍可复用';

-- 多数据集迁移（幂等）

-- 1) 补列
ALTER TABLE meta_table ADD COLUMN IF NOT EXISTS dataset_id TEXT NOT NULL DEFAULT 'default';
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS dataset_id TEXT NOT NULL DEFAULT 'default';
ALTER TABLE meta_metric ADD COLUMN IF NOT EXISTS dataset_id TEXT NOT NULL DEFAULT 'default';
ALTER TABLE meta_relation ADD COLUMN IF NOT EXISTS dataset_id TEXT NOT NULL DEFAULT 'default';
ALTER TABLE schema_chunk ADD COLUMN IF NOT EXISTS dataset_id TEXT NOT NULL DEFAULT 'default';

-- 2) 删旧外键（meta_column -> meta_table）
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_table_name_fkey;
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_dataset_table_name_fkey;

-- 3) 删旧唯一约束（名字因 PG 版本可能是 name_key 或 name_unique，都试一遍）
ALTER TABLE meta_table DROP CONSTRAINT IF EXISTS meta_table_name_key;
ALTER TABLE meta_table DROP CONSTRAINT IF EXISTS meta_table_name_unique;
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_table_name_name_key;
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_table_name_name_unique;
ALTER TABLE meta_metric DROP CONSTRAINT IF EXISTS meta_metric_code_key;
ALTER TABLE meta_metric DROP CONSTRAINT IF EXISTS meta_metric_code_unique;
ALTER TABLE schema_chunk DROP CONSTRAINT IF EXISTS schema_chunk_ref_key_key;
ALTER TABLE schema_chunk DROP CONSTRAINT IF EXISTS schema_chunk_ref_key_unique;

-- 4) 建复合唯一约束
ALTER TABLE meta_table DROP CONSTRAINT IF EXISTS meta_table_dataset_name_key;
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_dataset_table_name_key;
ALTER TABLE meta_metric DROP CONSTRAINT IF EXISTS meta_metric_dataset_code_key;
ALTER TABLE schema_chunk DROP CONSTRAINT IF EXISTS schema_chunk_dataset_ref_key_key;

CREATE UNIQUE INDEX IF NOT EXISTS ux_meta_table_dataset_name
    ON meta_table (dataset_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS ux_meta_column_dataset_table_name
    ON meta_column (dataset_id, table_name, name);
CREATE UNIQUE INDEX IF NOT EXISTS ux_meta_metric_dataset_code
    ON meta_metric (dataset_id, code);
CREATE UNIQUE INDEX IF NOT EXISTS ux_schema_chunk_dataset_ref_key
    ON schema_chunk (dataset_id, ref_key);
CREATE UNIQUE INDEX IF NOT EXISTS ux_meta_relation
    ON meta_relation (dataset_id, left_table, left_column, right_table, right_column);

COMMENT ON INDEX ux_meta_table_dataset_name IS '语义层表名在数据集内唯一：同一物理表可在不同数据集下各登记一次，互不覆盖';
COMMENT ON INDEX ux_meta_column_dataset_table_name IS '列在「数据集 + 表」内唯一；也是下面复合外键的被引用目标';
COMMENT ON INDEX ux_meta_metric_dataset_code IS '指标 code 在数据集内唯一：同名指标可在两个库各有各的口径';
COMMENT ON INDEX ux_schema_chunk_dataset_ref_key IS '同一数据集内一个 ref_key 只有一条 chunk，向量索引重建靠它做 DELETE + INSERT 幂等替换';
COMMENT ON INDEX ux_meta_relation IS '关联四元组在数据集内唯一，防止重复登记同一条 JOIN 路径导致 SQL 里出现重复 JOIN';

-- 5) 重建复合外键（meta_column -> meta_table，同数据集内随表删除级联）
ALTER TABLE meta_column DROP CONSTRAINT IF EXISTS meta_column_dataset_table_name_fkey;
ALTER TABLE meta_column
    ADD CONSTRAINT meta_column_dataset_table_name_fkey
        FOREIGN KEY (dataset_id, table_name)
            REFERENCES meta_table (dataset_id, name) ON DELETE CASCADE;

COMMENT ON CONSTRAINT meta_column_dataset_table_name_fkey ON meta_column IS '列随所属表删除而级联删除；用复合键是为了同数据集内约束，跨数据集同名表不会互相牵连';

COMMENT ON TABLE  meta_table IS '语义层-表';
COMMENT ON COLUMN meta_table.id IS '自增主键';
COMMENT ON COLUMN meta_table.dataset_id IS '所属数据集，多数据集隔离的根；同一物理表名可在不同数据集下各登记一次';
COMMENT ON COLUMN meta_table.name IS '物理表名，与业务库一致，数据集内唯一';
COMMENT ON COLUMN meta_table.biz_name IS '业务名，召回结果与 prompt 中展示的表名';
COMMENT ON COLUMN meta_table.description IS '表用途说明，参与关键词召回与 prompt 拼装';
COMMENT ON COLUMN meta_table.aliases IS '客服口语别名数组，如 订单/交易/单子，供关键词召回匹配';
COMMENT ON COLUMN meta_table.updated_at IS '最近更新时间，元数据变更时刷新';

COMMENT ON TABLE  meta_column IS '语义层-列';
COMMENT ON COLUMN meta_column.id IS '自增主键';
COMMENT ON COLUMN meta_column.dataset_id IS '所属数据集，与所属表同一数据集';
COMMENT ON COLUMN meta_column.table_name IS '所属表，与 dataset_id 一起外键指向 meta_table(dataset_id, name)，随表删除级联';
COMMENT ON COLUMN meta_column.name IS '物理列名';
COMMENT ON COLUMN meta_column.biz_name IS '业务名，如 订单金额、下单时间';
COMMENT ON COLUMN meta_column.data_type IS '数据类型：NUMBER / MONEY / DIM / ENUM / DATETIME';
COMMENT ON COLUMN meta_column.role IS '列角色：ID / FK / MEASURE / DIM / ENUM / TIME。只有 DIM / ENUM / TIME 会被展开进 prompt，ID 与 FK 刻意不给模型';
COMMENT ON COLUMN meta_column.description IS '列的业务含义，写明坑点（如 标价不是成交价）';
COMMENT ON COLUMN meta_column.aliases IS '口语别名数组，供关键词召回匹配';
COMMENT ON COLUMN meta_column.options IS '枚举字典 {编码:中文}，入参与出参的双向翻译都依赖它，非枚举列为 NULL';
COMMENT ON COLUMN meta_column.ord IS '同表内的展示顺序，保持与语义模型一致';

COMMENT ON TABLE  meta_metric IS '语义层-指标';
COMMENT ON COLUMN meta_metric.id IS '自增主键';
COMMENT ON COLUMN meta_metric.dataset_id IS '所属数据集，同一 code 可在不同数据集下各定义一次、口径互不影响';
COMMENT ON COLUMN meta_metric.code IS '指标编码，IR 里引用的就是它，数据集内唯一';
COMMENT ON COLUMN meta_metric.biz_name IS '指标业务名，如 订单总额、客单价';
COMMENT ON COLUMN meta_metric.expr IS '聚合表达式，编译器原样拼进 SELECT，如 SUM(t_order.amount)';
COMMENT ON COLUMN meta_metric.requires IS '依赖表数组，决定 FROM 起点与 JOIN 范围';
COMMENT ON COLUMN meta_metric.base_filter IS '口径条件，唯一允许原样拼入 SQL 的片段，模型无权改写';
COMMENT ON COLUMN meta_metric.unit IS '计量单位，如 元 / 笔，用于答案措辞';
COMMENT ON COLUMN meta_metric.default_time_col IS '默认时间列（全限定名，如 t_order.created_at）：用户只说"今年"没说按哪个时间列时用它。为空表示该指标没有天然时间维度，不要硬塞';
COMMENT ON COLUMN meta_metric.description IS '指标口径说明，写清边界（如 只算审核通过的退款）';
COMMENT ON COLUMN meta_metric.aliases IS '口语别名数组，供关键词召回匹配';
COMMENT ON COLUMN meta_metric.updated_at IS '最近更新时间，口径改动会刷新';

COMMENT ON TABLE  meta_relation IS '语义层-关联';
COMMENT ON COLUMN meta_relation.id IS '自增主键';
COMMENT ON COLUMN meta_relation.dataset_id IS '所属数据集，关联关系按数据集隔离';
COMMENT ON COLUMN meta_relation.left_table IS '关联左表（多端）';
COMMENT ON COLUMN meta_relation.left_column IS '关联左表的连接列';
COMMENT ON COLUMN meta_relation.right_table IS '关联右表（一端）';
COMMENT ON COLUMN meta_relation.right_column IS '关联右表的连接列';
COMMENT ON COLUMN meta_relation.rel_type IS '关联类型，当前均为 MANY_TO_ONE';
COMMENT ON COLUMN meta_relation.description IS '关联说明，如 订单明细 -> 订单';

-- 元数据语义化

ALTER TABLE meta_table  ADD COLUMN IF NOT EXISTS grain        TEXT;
ALTER TABLE meta_table  ADD COLUMN IF NOT EXISTS is_queryable BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE meta_table  ADD COLUMN IF NOT EXISTS is_sensitive BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE meta_table  ADD COLUMN IF NOT EXISTS reviewed     BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS unit          TEXT;
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS is_nullable   BOOLEAN DEFAULT TRUE;
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS sample_values JSONB;
ALTER TABLE meta_column ADD COLUMN IF NOT EXISTS reviewed      BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE meta_metric ADD COLUMN IF NOT EXISTS caliber_desc TEXT;
ALTER TABLE meta_metric ADD COLUMN IF NOT EXISTS priority     INT NOT NULL DEFAULT 0;
ALTER TABLE meta_metric ADD COLUMN IF NOT EXISTS reviewed     BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE meta_relation ADD COLUMN IF NOT EXISTS reviewed BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN meta_table.grain IS '粒度：一行代表什么（如 一笔订单 / 一笔订单明细）。骨架导入时从表注释里的「一行代表…」提取，决定聚合口径是否对得上';
COMMENT ON COLUMN meta_table.is_queryable IS '是否对外可问。false 时检索层不召回它，用于屏蔽内部表/中间表';
COMMENT ON COLUMN meta_table.is_sensitive IS '整表敏感。true 时检索层直接过滤且不告知存在，防探测';
COMMENT ON COLUMN meta_table.reviewed IS 'false = 骨架导入或 AI 生成的草稿表，尚未人工确认。与列的 reviewed 独立：表确认了不代表每列都确认过';

COMMENT ON COLUMN meta_column.unit IS '列级单位（元/人/次/%）。注释里的「金额（元）」会被解析到这里，供答案措辞与指标草稿复用';
COMMENT ON COLUMN meta_column.is_nullable IS '业务库里该列是否可空。可空列上的 != / NOT IN 必须带 IS NULL 兜底，这个标记是判断依据';
COMMENT ON COLUMN meta_column.sample_values IS '枚举列的真实取值采样 {值: 出现次数}，最多 30 条；只在注释没有字典且基数 < 50 时才采，供人工补中文标签。真实样例行不采集';
COMMENT ON COLUMN meta_column.reviewed IS 'false = 规则或 AI 生成的草稿，尚未人工确认。单列保存（PATCH）会自动置 true；体检页据此列出待办';

COMMENT ON COLUMN meta_metric.caliber_desc IS '口径的人话描述，如「不含退款、不含运费、仅统计已支付」。与 base_filter（SQL 片段，masked 下必须隐藏）分离，专门用于在答案里向用户回显口径';
COMMENT ON COLUMN meta_metric.priority IS '同义词冲突时的仲裁优先级，越大越优先。多个指标命中同一别名且优先级并列时，系统拒绝猜并列出候选';
COMMENT ON COLUMN meta_metric.reviewed IS 'false = 草稿（如骨架导入生成的候选指标），口径未确认。口径变更必须人亲自操作';

COMMENT ON COLUMN meta_relation.reviewed IS 'false = 由外键自动推导的候选关系，基数（MANY_TO_ONE）尚未确认';

-- 在线日志与反馈闭环

CREATE TABLE IF NOT EXISTS query_log (
    id            BIGSERIAL PRIMARY KEY,
    dataset_id    TEXT NOT NULL,
    question      TEXT NOT NULL,
    -- OK 答出来了 / EMPTY 查询成功但 0 行 / REFUSED 拒答（写操作、答不了）/ FAILED 链路失败
    outcome       TEXT NOT NULL,
    -- 失败或拒答发生的阶段：READ_ONLY / UNSUPPORTED / VALIDATE / COMPILE / EXEC / INTERNAL
    stage         TEXT,
    error         TEXT,
    metric        TEXT,
    ir            JSONB,
    -- 内部留存，用于复现；只在「日志明细」权限点下按条返回（旧注释写的"永不返回"已失效）
    sql_text      TEXT,
    -- 与 sql_text 配套的绑定参数（{p0: 2025-01-01, p1: 2026-01-01}）。
    sql_params    JSONB,
    model_version TEXT,
    rounds        INT,
    row_count     INT,
    elapsed_ms    BIGINT,
    cache_hit     BOOLEAN NOT NULL DEFAULT FALSE,
    -- 未命中原因（CacheMissReasonEnumVO 的 code）。
    cache_miss_reason TEXT,
    -- 开放平台：这次调用来自哪个 open_app。
    app_id        BIGINT,
    -- 开放平台：调用方传的终端用户标识（X-User-Ref）。
    user_ref      VARCHAR(64),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 浏览会话（T6.4）：浏览器生成、随 X-Session-Id 头带来的随机串。
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS session_id TEXT;

-- 开放平台来源两列。
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS app_id   BIGINT;
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS user_ref VARCHAR(64);

-- 未命中归因。
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS cache_miss_reason TEXT;

-- 绑定参数。
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS sql_params JSONB;
COMMENT ON COLUMN query_log.sql_params IS 'sql_text 的绑定参数（{p0: .., p1: ..}）。只存语句本身答不出"按什么范围查的"；通道 B（模型直写）把条件内联在语句里，此列为 NULL';

-- 执行步骤（开放平台）：复合查询一次要跑两条 SQL，而 sql_text 只能存一条。
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS plans JSONB;
COMMENT ON COLUMN query_log.plans IS '复合查询的执行步骤数组（每步含角色/指标/SQL）。单计划写 NULL，因此非空即等价于「这是一次复合查询」；排障时靠它看到分母那条查的是什么';
COMMENT ON COLUMN query_log.cache_miss_reason IS '计划缓存未命中原因（CacheMissReasonEnumVO 的 code）。NULL = 命中，或没走到缓存判定就早退（报表里单列 untracked，不要并进任何一档）';

-- 主流查询形态：某个域最近发生了什么。
CREATE INDEX IF NOT EXISTS ix_query_log_ds_created ON query_log (dataset_id, created_at DESC);
-- 会话历史：某个会话在这个域的最近 N 条。
CREATE INDEX IF NOT EXISTS ix_query_log_session ON query_log (dataset_id, session_id, id DESC);
-- 部分索引：只有非 OK 的才进索引。
CREATE INDEX IF NOT EXISTS ix_query_log_bad ON query_log (dataset_id, outcome) WHERE outcome <> 'OK';
-- 应用用量统计与被日志页「按应用筛选」共用：先 app_id 再时间倒序。
CREATE INDEX IF NOT EXISTS ix_query_log_app ON query_log (app_id, created_at DESC);

-- 待处置标记（处置对象是"那条问答"，不是某一条反馈）
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS triage_status TEXT NOT NULL DEFAULT 'NEW';
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS triage_note  TEXT;
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS triaged_at   TIMESTAMPTZ;
ALTER TABLE query_log ADD COLUMN IF NOT EXISTS fix_ref      TEXT;

-- 只服务 FAILED 视角里"还没人认领"那一档。
CREATE INDEX IF NOT EXISTS ix_query_log_failed_new
    ON query_log (dataset_id, created_at DESC)
 WHERE outcome <> 'OK' AND triage_status = 'NEW';

COMMENT ON COLUMN query_log.triage_status IS 'NEW 未处理 / ACKED 已认领 / FIXED 已修复 / IGNORED 不打算改。两个待处置视角（按反馈筛 / 按 outcome 筛）共用这一列';
COMMENT ON COLUMN query_log.triage_note IS '处理说明。标 IGNORED 时必填——"为什么不改"比"改了没"更难回忆';
COMMENT ON COLUMN query_log.fix_ref IS '线索：commit / 文档 / 示例 id / 外部工单号。存文本不存外键：工单系统丢了不该影响本地队列';
COMMENT ON COLUMN query_log.triaged_at IS '最后一次处理时间';

COMMENT ON TABLE  query_log IS '问答日志';
COMMENT ON COLUMN query_log.id IS '自增主键，同时是对外暴露给前端的 queryLogId（不透明数字，不含任何结构信息）';
COMMENT ON COLUMN query_log.dataset_id IS '所属数据集。日志必须按域分桶，否则两个域的答错率会被混成一个平均数';
COMMENT ON COLUMN query_log.question IS '用户原始问句，截断 500 字。这是失败样本复现的起点，也是补示例库的原料';
COMMENT ON COLUMN query_log.outcome IS '结局：OK 有结果 / EMPTY 执行成功但 0 行 / REFUSED 确定性拒答（写操作、模型说答不了）/ FAILED 校验编译执行失败';
COMMENT ON COLUMN query_log.stage IS '失败或拒答发生的阶段；OK 时为空。用它区分"模型没听懂"（VALIDATE）和"拼不出 SQL"（COMPILE）';
COMMENT ON COLUMN query_log.error IS '失败原因原文，截断 500 字。含表名列名，因此只在管理接口按需返回（管理接口本身即内网边界）';
COMMENT ON COLUMN query_log.metric IS '本次命中的指标 code；列表模式或失败为空。用它统计"哪些指标最容易答错"';
COMMENT ON COLUMN query_log.ir IS '归一化后的 IR（JSONB），用于离线复现。**永不通过管理接口返回**：它含真实表名列名';
COMMENT ON COLUMN query_log.sql_text IS '编译后的参数化 SQL（:p0/:p1 形式），用于复现与口径审计。含完整库结构，只在「日志明细」权限点下按条返回；列表接口永不返回';
COMMENT ON COLUMN query_log.model_version IS '语义层版本号。答错率按版本对比才有意义——换了一版元数据之后不重新算基线，等于拿两种秤称同一批货';
COMMENT ON COLUMN query_log.rounds IS '实际执行轮数（1 表示首轮就成功；>1 说明自愈过）。自愈率是模型理解能力的先行指标';
COMMENT ON COLUMN query_log.row_count IS '返回行数；失败为空';
COMMENT ON COLUMN query_log.elapsed_ms IS '端到端耗时（毫秒），含只读拦截与缓存查找';
COMMENT ON COLUMN query_log.cache_hit IS '是否命中语义缓存。用于核对缓存收益，也用于排除"慢是因为模型"这类误判';
COMMENT ON COLUMN query_log.created_at IS '提问时间';
COMMENT ON COLUMN query_log.session_id IS '浏览会话（X-Session-Id，浏览器生成的随机串）。只用于"最近问过什么"，不指向任何真实身份；为空表示这次请求没带会话头';
COMMENT ON COLUMN query_log.app_id IS '开放平台应用 id（open_app.id）。为空 = 平台自己前端发起的调用，不计入任何应用用量；开放平台的用量统计一律 where app_id = ?，不要用"租户 = ?"代替——同租户可能有多个应用，混起来就看不出谁在用';
COMMENT ON COLUMN query_log.user_ref IS '第三方传的终端用户标识（X-User-Ref，≤64，[A-Za-z0-9_.@-]）。只是审计标注，不是身份认证：第三方可任意填写，平台不校验它对应谁';

-- 问答反馈（T2.2）
CREATE TABLE IF NOT EXISTS query_feedback (
    id           BIGSERIAL PRIMARY KEY,
    query_log_id BIGINT NOT NULL REFERENCES query_log (id) ON DELETE CASCADE,
    -- WRONG_ANSWER 答错了 / WRONG_CALIBER 口径不对 / TOO_SLOW 太慢 / GOOD 有用
    verdict      TEXT NOT NULL,
    comment      TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_query_feedback_log_verdict
    ON query_feedback (query_log_id, verdict);

COMMENT ON TABLE  query_feedback IS '问答反馈';
COMMENT ON COLUMN query_feedback.id IS '反馈主键。自增，无业务含义，不要用于排序（按 created_at 排）';
COMMENT ON COLUMN query_feedback.query_log_id IS '关联的问答日志。级联删除：日志按保留期清理时，挂在上面的反馈一起走，不留孤儿行';
COMMENT ON COLUMN query_feedback.verdict IS '判断类型：WRONG_ANSWER 答错了 / WRONG_CALIBER 口径不对 / TOO_SLOW 太慢 / GOOD 有用。口径类单独一类，因为"数对了但口径不对"是最难自查、也最伤信任的一种错';
COMMENT ON COLUMN query_feedback.comment IS '可选补充说明，截断 1000 字。自由文本不参与任何逻辑判断，只供人看';
COMMENT ON COLUMN query_feedback.created_at IS '反馈时间';

COMMENT ON INDEX ux_query_feedback_log_verdict IS '同一条问答的同一类判断只留一条（重复点击幂等）；不同判断可并存，因为"答错了"与"太慢"是两件独立的事';

-- 开放平台：应用 / 应用变更审计

CREATE TABLE IF NOT EXISTS open_app (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       BIGINT       NOT NULL,
    -- 应用名，租户内唯一（见下方 ux_open_app_tenant_name）。
    name            VARCHAR(64)  NOT NULL,
    client_id       VARCHAR(32)  NOT NULL,
    -- 只存 bcrypt 哈希，永不返回明文、永不回填。
    secret_hash     VARCHAR(128) NOT NULL,
    -- 明文的前 12 位（sk_live_9f2b），列表用它和密钥管理里那份对上号。
    secret_prefix   VARCHAR(12)  NOT NULL,
    -- 这个应用能查的全部数据范围。
    dataset_code    VARCHAR(64)  NOT NULL,
    -- 空格分隔，与 token 响应里的 scope 字段同格式
    scopes          VARCHAR(255) NOT NULL,
    -- 每个应用独占一个令牌桶。
    qps             INT          NOT NULL DEFAULT 5,
    -- sliding 用着就续 / manual 到点必换。
    renew_mode      VARCHAR(16)  NOT NULL DEFAULT 'sliding',
    idle_ttl        INT          NOT NULL DEFAULT 7200,
    absolute_ttl    INT          NOT NULL DEFAULT 604800,
    -- 浮窗文案。
    ui_title        VARCHAR(32),
    ui_welcome      VARCHAR(255),
    ui_placeholder  VARCHAR(64),
    -- 0 启用 / 1 停用（若依惯例）。
    status          CHAR(1)      NOT NULL DEFAULT '0',
    -- 列表主列。
    last_used_at    TIMESTAMPTZ,
    remark          VARCHAR(255),
    del_flag        CHAR(1)      NOT NULL DEFAULT '0',
    create_by       VARCHAR(64),
    create_time     TIMESTAMPTZ  DEFAULT now(),
    update_by       VARCHAR(64),
    update_time     TIMESTAMPTZ
);

-- client_id 是外部唯一凭据。
CREATE UNIQUE INDEX IF NOT EXISTS ux_open_app_client_id ON open_app (client_id);

-- 应用名租户内唯一。
CREATE UNIQUE INDEX IF NOT EXISTS ux_open_app_tenant_name
    ON open_app (tenant_id, name) WHERE del_flag = '0';

-- 列表默认按「最近调用」倒序，且永远先按租户过滤；
CREATE INDEX IF NOT EXISTS ix_open_app_tenant_used
    ON open_app (tenant_id, last_used_at DESC) WHERE del_flag = '0';

-- 停用/删除数据集前要反查"哪些应用挂在它上面"。
CREATE INDEX IF NOT EXISTS ix_open_app_dataset ON open_app (dataset_code) WHERE del_flag = '0';

COMMENT ON TABLE  open_app IS '开放平台-应用。一个应用 = 一个租户 + 一个业务域 + 一组 scope；多域 = 多应用，刻意没有关联表';
COMMENT ON COLUMN open_app.id IS '应用主键。外部不暴露，只在本平台的管理接口与 query_log.app_id 里出现';
COMMENT ON COLUMN open_app.tenant_id IS '所属租户。0 = 平台自身；租户视角创建时由服务端覆盖，不信任前端传值';
COMMENT ON COLUMN open_app.name IS '应用名，租户内唯一（ux_open_app_tenant_name）。列表展示、重置秘钥时要求人工输入它做二次确认';
COMMENT ON COLUMN open_app.client_id IS 'OAuth2 客户端标识，全局唯一。创建时生成，之后不可修改（改了等于换一个应用）';
COMMENT ON COLUMN open_app.secret_hash IS 'client_secret 的 bcrypt 哈希。永不返回明文，平台自己也看不到；泄露时只能重置，不能找回';
COMMENT ON COLUMN open_app.secret_prefix IS 'client_secret 明文前 12 位，仅用于列表辨认"是密钥管理里的哪一份"。不含足够熵，不能当凭据';
COMMENT ON COLUMN open_app.dataset_code IS '绑定的业务域，一个应用只能一个。域随 token 下发，调用方不需要（也不能）自己指定';
COMMENT ON COLUMN open_app.scopes IS '授权的 scope，空格分隔：ask:query / ask:stream / feedback:write / stats:read。与 token 响应里的 scope 同格式';
COMMENT ON COLUMN open_app.qps IS '该应用独占的限流阈值，默认 5。按应用独立令牌桶，一个应用打满不影响同租户的其它应用；也正因如此才需要应用数上限（sys_tenant.open_app_quota）';
COMMENT ON COLUMN open_app.renew_mode IS 'token 续期方式：sliding 用着就续（默认）/ manual 到点必换。改它会影响已接入方的重换逻辑，属于高风险变更';
COMMENT ON COLUMN open_app.idle_ttl IS '闲置有效期（秒），默认 7200。sliding 下每次成功调用就顺延；没人用才过期';
COMMENT ON COLUMN open_app.absolute_ttl IS '绝对有效期（秒），默认 7 天。从签发那一刻算，用不用都一样到点，必须重换';
COMMENT ON COLUMN open_app.ui_title IS '浮窗标题。可空；NULL 或空串都由 profile 接口填平台默认值。改默认值不用对接方发版';
COMMENT ON COLUMN open_app.ui_welcome IS '浮窗欢迎语。可空；平台默认值不含任何行业词（同一套系统租给不同行业的租户），领域词由租户自己填';
COMMENT ON COLUMN open_app.ui_placeholder IS '输入框占位文案。可空；默认不写"请输入问题"——那是表单不是对话';
COMMENT ON COLUMN open_app.status IS '状态：0 启用 / 1 停用。停用立即失效该应用全部在途 token，且续期前会先查这一列';
COMMENT ON COLUMN open_app.last_used_at IS '最近一次成功调用的时间。开放应用没有心跳，这一列是判断"应用还活着吗、该不该回收配额"的唯一依据';
COMMENT ON COLUMN open_app.remark IS '备注，运维用';
COMMENT ON COLUMN open_app.update_time IS '最近更新时间。删除前要求"已停用满 7 天"就按这一列判（and update_time < now() - interval ''7 days''）';

COMMENT ON INDEX ux_open_app_client_id IS '客户端标识全局唯一：token 端点按它查应用，重复意味着两个应用共用一个桶';
COMMENT ON INDEX ux_open_app_tenant_name IS '应用名租户内唯一（部分索引：只看未删除行）。防止并发插出两个同名应用，导致重置秘钥的"输入应用名确认"失去意义';
COMMENT ON INDEX ix_open_app_tenant_used IS '列表与配额计数共用：先按租户过滤，再按最近调用倒序；部分索引排除已删除行';
COMMENT ON INDEX ix_open_app_dataset IS '按域反查应用：停用或删除业务域前，先确认没有应用挂在它上面';

-- 应用变更审计
CREATE TABLE IF NOT EXISTS open_app_log (
    id                 BIGSERIAL PRIMARY KEY,
    app_id             BIGINT      NOT NULL,
    -- CREATE / UPDATE / STATUS / SECRET / SELFTEST / DELETE
    action             VARCHAR(32) NOT NULL,
    -- ★ before/after 里绝不写 secret 明文或哈希，只写 secret_prefix。
    before_json        JSONB,
    after_json         JSONB,
    operator           VARCHAR(64),
    -- 操作者所属租户（平台超管 = 0）。
    operator_tenant_id BIGINT,
    -- 应用所属租户。
    tenant_id          BIGINT,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS ix_open_app_log_app ON open_app_log (app_id, created_at DESC);

COMMENT ON TABLE  open_app_log IS '开放平台-应用变更审计。回答"秘钥什么时候换过、谁换的"，是"租户可自助重置秘钥"这个授权的前提';
COMMENT ON COLUMN open_app_log.app_id IS '被操作的应用 id。不加外键：应用删除后审计仍须保留';
COMMENT ON COLUMN open_app_log.action IS '动作：CREATE 创建 / UPDATE 修改配置 / STATUS 启停 / SECRET 重置秘钥 / SELFTEST 测试连接 / DELETE 删除。SELFTEST 也记，出事时能看出"有没有人反复测"';
COMMENT ON COLUMN open_app_log.before_json IS '变更前的字段快照。secret 只写前缀（sk_live_a1b2），绝不写明文或哈希';
COMMENT ON COLUMN open_app_log.after_json IS '变更后的字段快照。与 before 对照即可看出"改了什么"；SECRET 动作靠前后 secret_prefix 不同来说明换了秘钥';
COMMENT ON COLUMN open_app_log.operator IS '操作者用户名';
COMMENT ON COLUMN open_app_log.operator_tenant_id IS '操作者所属租户，平台超管为 0。用来区分"租户自己换的"和"平台动的手"';
COMMENT ON COLUMN open_app_log.tenant_id IS '应用所属租户。跨租户操作时与 operator_tenant_id 不同，两者都要记';
COMMENT ON COLUMN open_app_log.created_at IS '操作时间。详情抽屉的「变更记录」按它倒序';

COMMENT ON INDEX ix_open_app_log_app IS '详情抽屉「变更记录」按应用倒序取最近 N 条；也是"这个应用最近被人动过没有"的唯一查询路径';

-- 语义计划缓存（计划缓存）

CREATE TABLE IF NOT EXISTS semantic_plan_cache (
    -- sha256(归一化问句 + 数据集 + 租户 + 模型档位 + 计划格式 + 语义指纹)。
    cache_key       TEXT PRIMARY KEY,
    dataset_code    TEXT NOT NULL,
    tenant_id       BIGINT NOT NULL,
    question_norm   TEXT NOT NULL,
    -- 模型档位（provider:model）。
    model_tier      TEXT NOT NULL,
    -- 计划格式：PLAN_FORMAT_VERSION + 提示词形状。
    plan_format     TEXT NOT NULL,
    semantic_digest TEXT NOT NULL,
    -- 校验通过的 IR（已归一：枚举翻成编码、外键维度已展开）。
    plan_json       JSONB NOT NULL,
    hit_count       INT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_hit_at     TIMESTAMPTZ
);

-- 排障与运营都要按数据集看"哪些问句占了缓存、多久没被用过"。
CREATE INDEX IF NOT EXISTS ix_spc_dataset
    ON semantic_plan_cache (dataset_code, last_hit_at DESC NULLS LAST);

COMMENT ON TABLE  semantic_plan_cache IS '计划缓存 语义计划缓存：问句 → 校验通过的 IR。只缓存计划不缓存结果，因为结果是业务数据的函数';
COMMENT ON COLUMN semantic_plan_cache.cache_key IS 'sha256(归一化问句|数据集|租户|模型档位|计划格式|语义指纹)。六项任一变化即换 key，旧条目自然失效（靠后续清理，不影响正确性）';
COMMENT ON COLUMN semantic_plan_cache.question_norm IS '归一化后的问句：NFKC 统一全角半角、空白压成一个、去句尾标点、ASCII 转小写。只做不影响语义的归一，不做同义词改写';
COMMENT ON COLUMN semantic_plan_cache.plan_format IS '计划格式版本 + 提示词形状。改动 prompt 文本、IR 字段、校验或编译语义、召回策略时必须提升版本，否则命中缓存等于改动没生效';
COMMENT ON COLUMN semantic_plan_cache.semantic_digest IS '语义层指纹：meta_table/meta_column/meta_metric/meta_relation 四个表的整行文本折成的 md5。改一个字节就变，用来替代没人维护的 dataset.revision';
COMMENT ON COLUMN semantic_plan_cache.plan_json IS '校验通过、已归一化的 IR。命中后仍会重新校验一次：校验很便宜，而"缓存里躺着一条编译不过的计划"最难查';
COMMENT ON COLUMN semantic_plan_cache.hit_count IS '命中次数。用于判断"这条值不值得留"；与 last_hit_at 一起看，从不命中的条目可以清掉';
