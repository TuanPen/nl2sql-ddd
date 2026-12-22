-- ⚠ 本文件只造数：表结构在 retail_pos_01_schema.sql，先跑那个再跑这个。

USE retail_pos;

SET SESSION cte_max_recursion_depth = 30000;

-- 维度




-- 事实



-- 门店
INSERT INTO pos_store VALUES
 (1,'朝阳大悦城店','北京','华北','2021-03-15',420.5,'OPEN'),
 (2,'西直门凯德店','北京','华北','2021-07-01',310.0,'OPEN'),
 (3,'中关村软件园店','北京','华北','2022-01-10',260.5,'OPEN'),
 (4,'南京西路店','上海','华东','2020-11-20',380.0,'OPEN'),
 (5,'陆家嘴中心店','上海','华东','2021-05-08',455.0,'OPEN'),
 (6,'五角场万达店','上海','华东','2022-03-22',290.0,'OPEN'),
 (7,'天河正佳店','广州','华南','2020-09-01',520.0,'OPEN'),
 (8,'福田COCOPARK店','深圳','华南','2021-09-15',365.0,'OPEN'),
 (9,'深圳湾万象城店','深圳','华南','2023-02-18',410.0,'OPEN'),
 (10,'杭州湖滨银泰店','杭州','华东','2022-06-30',330.0,'OPEN'),
 (11,'成都春熙路店','成都','西南','2021-12-05',295.0,'OPEN'),
 (12,'西安大雁塔店','西安','西北','2022-09-12',240.0,'CLOSED');

-- 品类
INSERT INTO pos_category VALUES
 (1,'食品',NULL),(2,'饮料',NULL),(3,'日用百货',NULL),(4,'生鲜',NULL),
 (5,'烘焙',NULL),(6,'冷冻食品',NULL),(7,'酒类',NULL),(8,'文具',NULL),
 (101,'休闲零食',1),(102,'方便速食',1),(103,'乳制品',1),
 (201,'碳酸饮料',2),(202,'果汁',2),(203,'茶饮',2),(204,'矿泉水',2),
 (301,'清洁用品',3),(302,'纸品',3),
 (401,'水果',4),(402,'蔬菜',4),
 (701,'啤酒',7),(702,'白酒',7);

-- 商品（60 个）
INSERT INTO pos_product
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < 60)
SELECT
  n,
  CONCAT((SELECT category_name FROM pos_category
          WHERE category_id = CASE WHEN n % 8 = 0 THEN 8 ELSE n % 8 END),
         '商品', LPAD(n, 2, '0')),
  CASE WHEN n % 8 = 0 THEN 8 ELSE n % 8 END,
  CONCAT('69', LPAD(n * 137 % 100000, 5, '0'), LPAD(n * 7 % 1000, 3, '0')),
  -- 成本 2.0 ~ 47.9 元；售价 = 成本 × 1.35
  ROUND(2 + (n * 13 % 460) / 10, 2),
  ROUND((2 + (n * 13 % 460) / 10) * 1.35, 2),
  CASE WHEN n % 17 = 0 THEN 'OFF_SALE' ELSE 'ON_SALE' END
FROM seq;

-- 会员（400 个）
INSERT INTO pos_member
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < 400)
SELECT n, CONCAT('会员', LPAD(n,3,'0')),
       LPAD(n * 37 % 10000, 4, '0'),
       CASE WHEN n % 10 IN (0,1) THEN 'GOLD'
            WHEN n % 10 IN (2,3,4) THEN 'SILVER'
            ELSE 'NORMAL' END,
       DATE_ADD('2020-01-01', INTERVAL (n * 11 % 2000) DAY),
       (n * 53) % 5000
FROM seq;

-- 订单头（14400 单 / 12 个月）
INSERT INTO pos_sale
    (sale_id, receipt_no, store_id, member_id, sale_date, sale_time,
     item_count, gross_amount, discount_amount, total_amount, pay_method)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < 14400)
SELECT
  n,
  CONCAT('R', DATE_FORMAT(DATE_ADD('2025-01-01',
          INTERVAL FLOOR((n-1)/1200) MONTH), '%Y%m'), LPAD(n, 5, '0')),
  (n * 7 % 11) + 1,
  CASE WHEN n % 5 IN (0,1,2) THEN (n * 13 % 400) + 1 ELSE NULL END,
  DATE_ADD(DATE_ADD('2025-01-01', INTERVAL FLOOR((n-1)/1200) MONTH),
           INTERVAL ((n * 3) % 28) DAY),
  MAKETIME(8 + (n * 11 % 14), (n * 17 % 60), 0),
  0, 0, 0, 0,                       -- 三个金额先置 0，下一步按明细回填
  ELT((n % 4) + 1, 'CASH', 'WECHAT', 'ALIPAY', 'CARD')
FROM seq;

-- 明细
INSERT INTO pos_sale_item
    (item_id, sale_id, product_id, qty, unit_price, discount_amount, amount)
SELECT
  s.sale_id * 10 + k.k,
  s.sale_id,
  ((s.sale_id * 7 + k.k * 13) % 60) + 1,
  ((s.sale_id + k.k) % 3) + 1,
  p.unit_price,
  CASE WHEN (s.sale_id + k.k) % 7 = 0
       THEN ROUND(p.unit_price * 0.1, 2) ELSE 0 END,
  ROUND((((s.sale_id + k.k) % 3) + 1) * p.unit_price
        - CASE WHEN (s.sale_id + k.k) % 7 = 0
               THEN ROUND(p.unit_price * 0.1, 2) ELSE 0 END, 2)
FROM pos_sale s
JOIN (SELECT 1 AS k UNION ALL SELECT 2 UNION ALL SELECT 3) k
  ON k.k <= IF(s.sale_id % 4 = 0, 2, 3)
JOIN pos_product p ON p.product_id = ((s.sale_id * 7 + k.k * 13) % 60) + 1;

-- 回填订单金额
UPDATE pos_sale s
JOIN (
    SELECT sale_id,
           SUM(amount)          AS amt,
           SUM(qty)             AS qty,
           SUM(discount_amount) AS disc
    FROM pos_sale_item GROUP BY sale_id
) i ON i.sale_id = s.sale_id
SET s.total_amount    = i.amt,
    s.gross_amount    = i.amt + i.disc,
    s.discount_amount = i.disc,
    s.item_count      = i.qty;

-- 退货（约 3%）
INSERT INTO pos_refund (refund_id, sale_id, refund_amount, reason, refund_date)
SELECT s.sale_id, s.sale_id,
       ROUND(s.total_amount * (0.3 + (s.sale_id % 8) / 10), 2),
       ELT((s.sale_id % 4) + 1, '质量问题', '不想要了', '发错货', '临期'),
       DATE_ADD(s.sale_date, INTERVAL 3 DAY)
FROM pos_sale s
WHERE s.sale_id % 33 = 0;

-- 自检
SELECT '门店' AS 对象, COUNT(*) AS 行数 FROM pos_store
UNION ALL SELECT '品类', COUNT(*) FROM pos_category
UNION ALL SELECT '商品', COUNT(*) FROM pos_product
UNION ALL SELECT '会员', COUNT(*) FROM pos_member
UNION ALL SELECT '订单', COUNT(*) FROM pos_sale
UNION ALL SELECT '明细', COUNT(*) FROM pos_sale_item
UNION ALL SELECT '退货', COUNT(*) FROM pos_refund;

-- 交叉验算：订单头合计 vs 明细合计，必须为 0 差额
SELECT '订单头合计' AS 口径, ROUND(SUM(total_amount), 2) AS 金额 FROM pos_sale
UNION ALL
SELECT '明细合计', ROUND(SUM(amount), 2) FROM pos_sale_item
UNION ALL
SELECT '差额(必须0)', ROUND((SELECT SUM(total_amount) FROM pos_sale)
                          - (SELECT SUM(amount) FROM pos_sale_item), 2);
