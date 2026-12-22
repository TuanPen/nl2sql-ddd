-- SaaS 订阅库造数（确定性）

\connect saas_biz

-- 套餐
INSERT INTO saas_plan VALUES
 (1, 'Basic',      'MONTHLY',  99.00,  5),
 (2, 'Pro',        'MONTHLY', 299.00, 10),
 (3, 'Enterprise', 'MONTHLY', 899.00, 50),
 (4, 'Pro-Annual', 'YEARLY', 2990.00, 10);

-- 客户公司（120）
INSERT INTO saas_account
SELECT
  n,
  (ARRAY['杭州','苏州','成都','武汉','南京','西安','青岛','长沙'])[(n % 8) + 1]
    || (ARRAY['智联','云图','博远','天工','恒信','联创','华翔','博思'])[(n % 8) + 1]
    || '科技' || LPAD(n::text, 3, '0'),
  (ARRAY['电商','制造','金融','教育','医疗','物流','SaaS','零售'])[(n % 8) + 1],
  20 + (n * 37 % 980),
  (ARRAY['杭州','苏州','成都','武汉','南京','西安','青岛','长沙','深圳','北京'])[(n % 10) + 1],
  DATE '2023-06-01' + ((n * 17) % 500),
  (ARRAY['ADS','OUTBOUND','REFERRAL','EVENT'])[(n % 4) + 1]
FROM generate_series(1, 120) AS n;

-- 订阅（180）
INSERT INTO saas_subscription
    (sub_id, account_id, plan_id, seats, started_at, ended_at, status, cancel_reason)
WITH base AS (
    SELECT
      gs AS sub_id,
      -- 180 张订阅映射到 120 个账号：1..120 一对一，121..180 再挂到账号 1..60
      CASE WHEN gs <= 120 THEN gs ELSE gs - 120 END AS account_id,
      ((gs * 7) % 4) + 1 AS plan_id,
      5 + (gs * 13 % 60) AS seats,
      DATE '2024-01-01' + ((gs * 11) % 600) AS started_at
    FROM generate_series(1, 180) AS gs
)
SELECT
  sub_id, account_id, plan_id, seats, started_at,
  -- 取消日期必须落在数据区间内：原来用 started_at + 最多 420 天，
  CASE WHEN sub_id % 100 < 28
       THEN LEAST(started_at + ((sub_id * 23) % 420), DATE '2025-12-31') END AS ended_at,
  CASE WHEN sub_id % 100 < 28 THEN 'CANCELED' ELSE 'ACTIVE' END,
  CASE WHEN sub_id % 100 < 28
       THEN (ARRAY['价格太高','功能不满足','换了竞品','公司关停'])[(sub_id % 4) + 1] END
FROM base
WHERE started_at <= DATE '2025-12-01';

-- 月度账单
INSERT INTO saas_invoice (invoice_id, sub_id, account_id, period_month, amount, paid, paid_date)
SELECT
  ROW_NUMBER() OVER (ORDER BY s.sub_id, m.mon)::bigint AS invoice_id,
  s.sub_id,
  s.account_id,
  m.mon::date,
  ROUND(s.seats * p.unit_price, 2),
  -- 88% 已收款（按订阅与月份取模，保证确定性）
  (s.sub_id + EXTRACT(MONTH FROM m.mon)::int) % 9 <> 0,
  CASE WHEN (s.sub_id + EXTRACT(MONTH FROM m.mon)::int) % 9 <> 0
       THEN (m.mon::date + 5) ELSE NULL END
FROM saas_subscription s
JOIN saas_plan p ON p.plan_id = s.plan_id
CROSS JOIN LATERAL generate_series(
    date_trunc('month', s.started_at)::date,
    LEAST(COALESCE(date_trunc('month', s.ended_at)::date, DATE '2025-12-01'),
          DATE '2025-12-01'),
    INTERVAL '1 month'
) AS m(mon)
WHERE date_trunc('month', s.started_at)::date <= DATE '2025-12-01';

-- 工单（800）
INSERT INTO saas_ticket (ticket_id, account_id, category, priority, created_at, resolved_at, csat)
SELECT
  n,
  (n * 7 % 120) + 1,
  (ARRAY['BUG','HOWTO','BILLING','OUTAGE'])[(n % 4) + 1],
  (ARRAY['P3','P3','P2','P1'])[(n % 4) + 1],
  TIMESTAMP '2025-01-01 00:00:00' + ((n * 37) % 330) * INTERVAL '1 day'
      + ((n * 13) % 24) * INTERVAL '1 hour',
  -- 90% 已解决，解决时长 2~50 小时
  CASE WHEN n % 10 <> 0
       THEN TIMESTAMP '2025-01-01 00:00:00' + ((n * 37) % 330) * INTERVAL '1 day'
            + ((n * 13) % 24) * INTERVAL '1 hour'
            + (2 + (n * 7 % 48)) * INTERVAL '1 hour'
       END,
  CASE WHEN n % 10 <> 0 THEN 3 + (n % 3) END
FROM generate_series(1, 800) AS n;

-- 自检
SELECT '套餐' AS 对象, COUNT(*) AS 行数 FROM saas_plan
UNION ALL SELECT '客户公司', COUNT(*) FROM saas_account
UNION ALL SELECT '订阅', COUNT(*) FROM saas_subscription
UNION ALL SELECT '账单', COUNT(*) FROM saas_invoice
UNION ALL SELECT '工单', COUNT(*) FROM saas_ticket;

-- 口径自检：ACTIVE 订阅数、2025-12 的 MRR、取消率
SELECT
  (SELECT COUNT(*) FROM saas_subscription WHERE status='ACTIVE') AS active_subs,
  (SELECT ROUND(SUM(amount),2) FROM saas_invoice WHERE period_month = '2025-12-01') AS mrr_2025_12,
  (SELECT ROUND(100.0 * COUNT(*) FILTER (WHERE status='CANCELED') / COUNT(*), 1)
     FROM saas_subscription) AS cancel_pct;
