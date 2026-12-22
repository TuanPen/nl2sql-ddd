-- 电商库（order_biz，PostgreSQL）扩量造数

\connect order_biz

-- 维度
INSERT INTO t_customer (id, cust_name, industry, region, level, created_at)
SELECT
  1000 + n,
  (ARRAY['恒信','博远','天工','联创','华翔','正泰','德昌','金桥'])[(n % 8) + 1]
    || (ARRAY['机械','电子','医疗','贸易','物流','材料'])[(n % 6) + 1]
    || LPAD(n::text, 3, '0'),
  (ARRAY['C1','C2','C3'])[(n % 3) + 1],
  (ARRAY['R1','R2','R3','R4'])[(n % 4) + 1],
  (ARRAY['A','B','C'])[(n % 3) + 1],
  DATE '2024-01-01' + ((n * 13) % 500)
FROM generate_series(1, 488) AS n
ON CONFLICT (id) DO NOTHING;

-- 商品：追加到 80
INSERT INTO t_product (id, prod_name, category_id, list_price, cost_price, status, created_at)
SELECT
  100 + n,
  (ARRAY['精密','标准','工业','高强','耐热','轻量'])[(n % 6) + 1]
    || (ARRAY['轴承','电容','传感器','连接器','阀体','机壳'])[(n % 6) + 1]
    || LPAD(n::text, 2, '0'),
  (n % 8) + 1,
  ROUND(20 + (n * 37 % 400), 2),
  ROUND((20 + (n * 37 % 400)) * 0.62, 2),
  'ON_SALE',
  DATE '2024-06-01'
FROM generate_series(1, 56) AS n
ON CONFLICT (id) DO NOTHING;

-- 销售员：追加到 20
INSERT INTO t_sales_rep (id, emp_name, dept, hired_at)
SELECT
  100 + n,
  (ARRAY['陈','林','黄','吴','周','徐','孙','马','朱','胡'])[(n % 10) + 1]
    || (ARRAY['静','伟','强','娜','洋','丽','磊','涛','敏','鹏'])[(n % 10) + 1],
  (ARRAY['华东大区','华南大区','华北大区','西南大区'])[(n % 4) + 1],
  DATE '2022-01-01' + ((n * 29) % 700)
FROM generate_series(1, 12) AS n
ON CONFLICT (id) DO NOTHING;

-- 订单头（3000 单）
INSERT INTO t_order (id, customer_id, amount, status, channel, city, sales_rep_id, created_at)
SELECT
  1000 + n,
  -- 客户从 1~500（原 12 个 + 新增 488 个）
  (n * 17 % 500) + 1,
  0,                                    -- 金额下一步按明细回填
  (ARRAY['2','3','3','3','4'])[(n % 5) + 1],   -- 3 最多，贴近真实
  (ARRAY['APP','WX','OFFLINE'])[(n % 3) + 1],
  (ARRAY['上海','北京','深圳','广州','杭州','成都','苏州','天津','武汉','西安'])[(n % 10) + 1],
  -- 销售员：原 8 个 + 新增 12 个
  (n * 7 % 20) + 1,
  TIMESTAMP '2025-01-01 09:00:00' + ((n * 37) % 660) * INTERVAL '1 day'
      + ((n * 13) % 10) * INTERVAL '1 hour'
FROM generate_series(1, 3000) AS n
ON CONFLICT (id) DO NOTHING;

-- 明细（每单 3 行）
INSERT INTO t_order_item (id, order_id, product_id, qty, unit_price, discount_amount)
SELECT
  -- id 用高位偏移：o.id*10+k 会与既有明细（1~101）以及彼此冲突，
  (100000 + o.id * 10 + k)::bigint,
  o.id,
  -- 商品 1~80（原 24 + 新增 56）
  ((o.id * 7 + k * 11) % 80) + 1,
  ((o.id + k) % 5) + 1,
  p.list_price,
  CASE WHEN (o.id + k) % 9 = 0 THEN ROUND(p.list_price * 0.08, 2) ELSE 0 END
FROM t_order o
JOIN (SELECT 1 AS k UNION ALL SELECT 2 UNION ALL SELECT 3) k ON TRUE
JOIN t_product p ON p.id = ((o.id * 7 + k * 11) % 80) + 1
WHERE o.id >= 1001
ON CONFLICT (id) DO NOTHING;

-- 回填订单金额
UPDATE t_order o
SET amount = agg.amt
FROM (
    SELECT order_id, ROUND(SUM(qty * unit_price - discount_amount), 2) AS amt
    FROM t_order_item GROUP BY order_id
) agg
WHERE agg.order_id = o.id AND o.id >= 1001;

-- 支付 / 退款 / 发货
INSERT INTO t_payment (id, order_id, pay_method, amount, status, paid_at)
SELECT
  3000 + o.id,
  o.id,
  (ARRAY['ALIPAY','WECHAT','TRANSFER','CASH'])[(o.id % 4) + 1],
  o.amount,
  'SUCCESS',
  o.created_at + INTERVAL '2 hour'
FROM t_order o
WHERE o.id >= 1001
ON CONFLICT (id) DO NOTHING;

INSERT INTO t_refund (id, order_id, refund_amount, reason, status, created_at)
SELECT
  2000 + o.id,
  o.id,
  ROUND(o.amount * 0.35, 2),
  (ARRAY['质量问题','发错货','不想要了','其他'])[(o.id % 4) + 1],
  'APPROVED',
  o.created_at + INTERVAL '4 day'
FROM t_order o
WHERE o.id >= 1001 AND o.id % 41 = 0
ON CONFLICT (id) DO NOTHING;

INSERT INTO t_shipment (id, order_id, warehouse, carrier, status, shipped_at, delivered_at)
SELECT
  4000 + o.id,
  o.id,
  (ARRAY['WH-SH','WH-BJ','WH-GZ'])[(o.id % 3) + 1],
  (ARRAY['顺丰','京东物流','德邦'])[(o.id % 3) + 1],
  'DELIVERED',
  o.created_at + INTERVAL '1 day',
  o.created_at + INTERVAL '3 day'
FROM t_order o
WHERE o.id >= 1001 AND o.status <> '2'
ON CONFLICT (id) DO NOTHING;

-- 自检
SELECT '客户' AS 对象, COUNT(*) AS 行数 FROM t_customer
UNION ALL SELECT '商品', COUNT(*) FROM t_product
UNION ALL SELECT '销售员', COUNT(*) FROM t_sales_rep
UNION ALL SELECT '订单', COUNT(*) FROM t_order
UNION ALL SELECT '明细', COUNT(*) FROM t_order_item
UNION ALL SELECT '支付', COUNT(*) FROM t_payment
UNION ALL SELECT '退款', COUNT(*) FROM t_refund
UNION ALL SELECT '发货', COUNT(*) FROM t_shipment;

-- 口径自检：订单头合计 vs 明细合计，差额必须为 0
SELECT '订单头合计' AS 口径, ROUND(SUM(amount), 2) AS 金额 FROM t_order
UNION ALL SELECT '明细合计', ROUND(SUM(qty * unit_price - discount_amount), 2) FROM t_order_item;

SELECT '时间范围: ' || MIN(created_at)::date || ' ~ ' || MAX(created_at)::date AS r FROM t_order;
