-- PostgreSQL + pgvector 初始化脚本（幂等，可重复执行）

-- 3) 向量召回表：schema_chunk（vector(1024) + HNSW 余弦索引）

-- 6. 业务示例表：订单域
CREATE TABLE IF NOT EXISTS t_customer (
    id         BIGINT PRIMARY KEY,
    cust_name  VARCHAR(64) NOT NULL,
    industry   VARCHAR(8),
    region     VARCHAR(8),
    level      VARCHAR(8),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_sales_rep (
    id       BIGINT PRIMARY KEY,
    emp_name VARCHAR(32) NOT NULL,
    dept     VARCHAR(32),
    hired_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_category (
    id        BIGINT PRIMARY KEY,
    cat_name  VARCHAR(32) NOT NULL,
    parent_id BIGINT
);

CREATE TABLE IF NOT EXISTS t_product (
    id          BIGINT PRIMARY KEY,
    prod_name   VARCHAR(64) NOT NULL,
    category_id BIGINT,
    list_price  DECIMAL(12,2) NOT NULL,
    cost_price  DECIMAL(12,2) NOT NULL,
    status      VARCHAR(16),
    created_at  TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_order (
    id           BIGINT PRIMARY KEY,
    customer_id  BIGINT NOT NULL,
    amount       DECIMAL(12,2) NOT NULL,
    status       VARCHAR(8),
    channel      VARCHAR(16),
    city         VARCHAR(32),
    sales_rep_id BIGINT,
    created_at   TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_order_item (
    id              BIGINT PRIMARY KEY,
    order_id        BIGINT NOT NULL,
    product_id      BIGINT NOT NULL,
    qty             INT NOT NULL,
    unit_price      DECIMAL(12,2) NOT NULL,
    discount_amount DECIMAL(12,2) NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS t_payment (
    id         BIGINT PRIMARY KEY,
    order_id   BIGINT NOT NULL,
    pay_method VARCHAR(16),
    amount     DECIMAL(12,2) NOT NULL,
    status     VARCHAR(16),
    paid_at    TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_refund (
    id            BIGINT PRIMARY KEY,
    order_id      BIGINT NOT NULL,
    refund_amount DECIMAL(12,2) NOT NULL,
    reason        VARCHAR(16),
    status        VARCHAR(16),
    created_at    TIMESTAMP
);

CREATE TABLE IF NOT EXISTS t_shipment (
    id           BIGINT PRIMARY KEY,
    order_id     BIGINT NOT NULL,
    warehouse    VARCHAR(16),
    carrier      VARCHAR(16),
    status       VARCHAR(16),
    shipped_at   TIMESTAMP,
    delivered_at TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_order_created_at ON t_order (created_at);
CREATE INDEX IF NOT EXISTS idx_order_customer ON t_order (customer_id);
CREATE INDEX IF NOT EXISTS idx_item_order ON t_order_item (order_id);
CREATE INDEX IF NOT EXISTS idx_refund_order ON t_refund (order_id);
CREATE INDEX IF NOT EXISTS idx_shipment_order ON t_shipment (order_id);

-- 7. 表与字段注释

-- 7.1 语义层


COMMENT ON TABLE  schema_chunk IS '向量召回表：一段业务语义一条 chunk，embedding 存 pgvector 并挂 HNSW 余弦索引';
COMMENT ON COLUMN schema_chunk.id IS '自增主键';
COMMENT ON COLUMN schema_chunk.chunk_type IS 'chunk 类型：TABLE / COLUMN / METRIC';
COMMENT ON COLUMN schema_chunk.ref_key IS '唯一引用键：t_order / t_order.amount / order_amount，唯一';
COMMENT ON COLUMN schema_chunk.content IS '用于生成 embedding 的文本，由表名、业务名、别名与说明拼成';
COMMENT ON COLUMN schema_chunk.embedding IS '1024 维向量，维度必须与 nl2sql.embedding.dimension 及向量化模型一致';
COMMENT ON COLUMN schema_chunk.updated_at IS '最近写入时间';

-- 7.2 业务表：订单域
COMMENT ON TABLE  t_customer IS '客户：签约客户档案，一行代表一家企业。行业、区域、等级三个属性都在这里';
COMMENT ON COLUMN t_customer.id IS '客户ID，主键';
COMMENT ON COLUMN t_customer.cust_name IS '客户名称，企业全称';
COMMENT ON COLUMN t_customer.industry IS '所属行业（枚举编码）：C1=制造业 C2=零售贸易 C3=医药健康';
COMMENT ON COLUMN t_customer.region IS '所属销售大区（枚举编码）：R1=华东 R2=华北 R3=华南 R4=西南，与订单的下单城市是两个不同维度，容易混';
COMMENT ON COLUMN t_customer.level IS '客户等级（枚举编码）：A=A类(战略) B=B类(重点) C=C类(普通)，只说「等级」时有歧义，需结合上下文';
COMMENT ON COLUMN t_customer.created_at IS '签约时间（客户建档时间），不是下单时间';

COMMENT ON TABLE  t_sales_rep IS '销售员：内部销售人员档案，订单的业绩归属人';
COMMENT ON COLUMN t_sales_rep.id IS '销售员ID，主键';
COMMENT ON COLUMN t_sales_rep.emp_name IS '销售员姓名';
COMMENT ON COLUMN t_sales_rep.dept IS '所属部门';
COMMENT ON COLUMN t_sales_rep.hired_at IS '入职时间';

COMMENT ON TABLE  t_category IS '商品类目：一级类目字典，通过 t_product.category_id 关联';
COMMENT ON COLUMN t_category.id IS '类目ID，主键';
COMMENT ON COLUMN t_category.cat_name IS '类目名称，如 工业设备、电子元件';
COMMENT ON COLUMN t_category.parent_id IS '上级类目ID，当前只有一级类目，该列全为 NULL';

COMMENT ON TABLE  t_product IS '商品：商品档案。list_price 是标价，成交价在 t_order_item.unit_price 上，两者可以不同';
COMMENT ON COLUMN t_product.id IS '商品ID，主键';
COMMENT ON COLUMN t_product.prod_name IS '商品名称';
COMMENT ON COLUMN t_product.category_id IS '所属类目，外键 → t_category.id';
COMMENT ON COLUMN t_product.list_price IS '商品标价（目录价）。不是成交价，算销售额不能用这一列，要用 t_order_item.unit_price';
COMMENT ON COLUMN t_product.cost_price IS '商品成本价（单位成本），毛利额 = 明细成交额 － 数量 × 成本价';
COMMENT ON COLUMN t_product.status IS '商品状态（枚举编码）：ON_SALE=在售 OFF_SALE=停售';
COMMENT ON COLUMN t_product.created_at IS '上架/建档时间';

COMMENT ON TABLE  t_order IS '订单：客户下单的交易主表，一行代表一笔订单。amount 是含税成交额，已退款订单在指标口径里排除';
COMMENT ON COLUMN t_order.id IS '订单ID，主键';
COMMENT ON COLUMN t_order.customer_id IS '客户ID，外键 → t_customer.id，代表下单的企业';
COMMENT ON COLUMN t_order.amount IS '订单金额（元）：等于该订单所有明细行的（数量 × 成交单价 － 折扣金额）之和';
COMMENT ON COLUMN t_order.status IS '订单状态（枚举编码）：1=待付款 2=已付款 3=已完成 4=已退款。指标口径默认排除 4，可空列上写 != 会漏 NULL 行';
COMMENT ON COLUMN t_order.channel IS '下单渠道（枚举编码）：WX=微信小程序 APP=自有App OFFLINE=线下签约';
COMMENT ON COLUMN t_order.city IS '下单城市（中文直存，8 个取值）。与客户的所属区域不是同一个维度';
COMMENT ON COLUMN t_order.sales_rep_id IS '归属销售员，外键 → t_sales_rep.id，订单业绩归属人';
COMMENT ON COLUMN t_order.created_at IS '下单时间。订单域所有时间统计默认用这一列';

COMMENT ON TABLE  t_order_item IS '订单明细：一行代表一种商品。数量与金额类统计从这里出发，各行金额之和严格等于订单金额';
COMMENT ON COLUMN t_order_item.id IS '明细ID，主键';
COMMENT ON COLUMN t_order_item.order_id IS '所属订单，外键 → t_order.id';
COMMENT ON COLUMN t_order_item.product_id IS '商品，外键 → t_product.id';
COMMENT ON COLUMN t_order_item.qty IS '购买数量（件）';
COMMENT ON COLUMN t_order_item.unit_price IS '成交单价（元），可能低于商品标价';
COMMENT ON COLUMN t_order_item.discount_amount IS '本行折扣总额（元），已从成交额中扣除。行金额 = qty × unit_price － discount_amount';

COMMENT ON TABLE  t_payment IS '支付流水：一笔订单可能有多条（失败后重试），只有 status=SUCCESS 才算回款';
COMMENT ON COLUMN t_payment.id IS '支付流水ID，主键';
COMMENT ON COLUMN t_payment.order_id IS '所属订单，外键 → t_order.id';
COMMENT ON COLUMN t_payment.pay_method IS '支付方式（枚举编码）：ALIPAY=支付宝 WECHAT=微信支付 BANK=银行转账 CASH=现金';
COMMENT ON COLUMN t_payment.amount IS '本条流水的支付金额（元）';
COMMENT ON COLUMN t_payment.status IS '支付状态（枚举编码）：SUCCESS=支付成功 FAILED=支付失败。失败流水不计回款';
COMMENT ON COLUMN t_payment.paid_at IS '支付完成时间，失败流水为 NULL';

COMMENT ON TABLE  t_refund IS '退款单：独立事实表，不挂在订单金额上。只有 APPROVED 的退款单计入退款指标，待审核与已驳回不算';
COMMENT ON COLUMN t_refund.id IS '退款单ID，主键';
COMMENT ON COLUMN t_refund.order_id IS '所属订单，外键 → t_order.id';
COMMENT ON COLUMN t_refund.refund_amount IS '本张退款单的退款金额（元），可能小于订单金额（部分退款）';
COMMENT ON COLUMN t_refund.reason IS '退款原因（枚举编码）：QUALITY=质量问题 DELAY=发货延迟 WRONG=发错货 OTHER=其他';
COMMENT ON COLUMN t_refund.status IS '退款状态（枚举编码）：APPROVED=审核通过 REJECTED=已驳回 PENDING=待审核。指标口径只统计 APPROVED';
COMMENT ON COLUMN t_refund.created_at IS '退款申请时间。退款类统计默认用这一列，不是下单时间';

COMMENT ON TABLE  t_shipment IS '发货单：订单的发货履约记录。待付款订单没有发货单';
COMMENT ON COLUMN t_shipment.id IS '发货单ID，主键';
COMMENT ON COLUMN t_shipment.order_id IS '所属订单，外键 → t_order.id';
COMMENT ON COLUMN t_shipment.warehouse IS '发货仓库（出货仓）';
COMMENT ON COLUMN t_shipment.carrier IS '承运商（枚举编码）：SF=顺丰 YTO=圆通 ZTO=中通 DEBANG=德邦';
COMMENT ON COLUMN t_shipment.status IS '物流状态（枚举编码）：PENDING=待发货 SHIPPING=运输中 DELIVERED=已签收';
COMMENT ON COLUMN t_shipment.shipped_at IS '出库发货时间。发货类统计默认用这一列';
COMMENT ON COLUMN t_shipment.delivered_at IS '客户签收时间，运输中的发货单为 NULL';
