-- SaaS 订阅业务库（PostgreSQL，库名 saas_biz）

DROP DATABASE IF EXISTS saas_biz;
CREATE DATABASE saas_biz;

\connect saas_biz

CREATE TABLE saas_plan (
    plan_id      INT PRIMARY KEY,
    plan_name    VARCHAR(32)   NOT NULL,
    billing_cycle VARCHAR(8)   NOT NULL,   -- MONTHLY / YEARLY
    unit_price   NUMERIC(10,2) NOT NULL,   -- 每席位单价（按 cycle 计）
    seat_included INT          NOT NULL    -- 基础包含席位数
);
COMMENT ON TABLE saas_plan IS '订阅套餐';
COMMENT ON COLUMN saas_plan.unit_price IS '每席位数/每计费周期的单价（元）';

CREATE TABLE saas_account (
    account_id   INT PRIMARY KEY,
    company_name VARCHAR(64) NOT NULL,
    industry     VARCHAR(24) NOT NULL,
    employee_cnt INT         NOT NULL,
    city         VARCHAR(24) NOT NULL,
    signup_date  DATE        NOT NULL,
    source       VARCHAR(16) NOT NULL     -- ADS/OUTBOUND/REFERRAL/EVENT
);
COMMENT ON TABLE saas_account IS '客户公司';

CREATE TABLE saas_subscription (
    sub_id       INT PRIMARY KEY,
    account_id   INT         NOT NULL,
    plan_id      INT         NOT NULL,
    seats        INT         NOT NULL,
    started_at   DATE        NOT NULL,
    ended_at     DATE        NULL,        -- NULL = 仍在订阅
    status       VARCHAR(12) NOT NULL,    -- ACTIVE / CANCELED
    cancel_reason VARCHAR(32) NULL
);
COMMENT ON TABLE saas_subscription IS '订阅关系；status=ACTIVE 表示仍在生效，end_at 为空或晚于统计日';
COMMENT ON COLUMN saas_subscription.ended_at IS '取消日期；NULL 表示至今仍在订阅';
COMMENT ON COLUMN saas_subscription.seats IS '购买的席位数';

CREATE TABLE saas_invoice (
    invoice_id   BIGINT PRIMARY KEY,
    sub_id       INT           NOT NULL,
    account_id   INT           NOT NULL,
    period_month DATE          NOT NULL,   -- 当月的 1 号
    amount       NUMERIC(12,2) NOT NULL,
    paid         BOOLEAN       NOT NULL,
    paid_date    DATE          NULL
);
COMMENT ON TABLE saas_invoice IS '月度账单；period_month 为该月 1 号';
COMMENT ON COLUMN saas_invoice.amount IS '该月应收金额';

CREATE TABLE saas_ticket (
    ticket_id    BIGINT PRIMARY KEY,
    account_id   INT         NOT NULL,
    category     VARCHAR(16) NOT NULL,    -- BUG/HOWTO/BILLING/OUTAGE
    priority     VARCHAR(8)  NOT NULL,    -- P1/P2/P3
    created_at   TIMESTAMP   NOT NULL,
    resolved_at  TIMESTAMP   NULL,
    csat         INT         NULL         -- 1~5
);
COMMENT ON TABLE saas_ticket IS '支持工单';
COMMENT ON COLUMN saas_ticket.csat IS '客户满意度 1~5，未解决为 NULL';

-- 列业务名（内省直接取 COLUMN_COMMENT 作为 bizName）
COMMENT ON COLUMN saas_plan.plan_id IS '套餐ID';
COMMENT ON COLUMN saas_plan.plan_name IS '套餐名称';
COMMENT ON COLUMN saas_plan.billing_cycle IS '计费周期';
COMMENT ON COLUMN saas_plan.seat_included IS '基础席位数';
COMMENT ON COLUMN saas_account.account_id IS '客户ID';
COMMENT ON COLUMN saas_account.company_name IS '公司名称';
COMMENT ON COLUMN saas_account.industry IS '所属行业';
COMMENT ON COLUMN saas_account.employee_cnt IS '员工人数';
COMMENT ON COLUMN saas_account.city IS '城市';
COMMENT ON COLUMN saas_account.signup_date IS '注册日期';
COMMENT ON COLUMN saas_account.source IS '获客渠道';
COMMENT ON COLUMN saas_subscription.sub_id IS '订阅ID';
COMMENT ON COLUMN saas_subscription.account_id IS '客户ID';
COMMENT ON COLUMN saas_subscription.plan_id IS '套餐ID';
COMMENT ON COLUMN saas_subscription.started_at IS '开通日期';
COMMENT ON COLUMN saas_subscription.status IS '订阅状态';
COMMENT ON COLUMN saas_subscription.cancel_reason IS '取消原因';
COMMENT ON COLUMN saas_invoice.invoice_id IS '账单ID';
COMMENT ON COLUMN saas_invoice.sub_id IS '订阅ID';
COMMENT ON COLUMN saas_invoice.account_id IS '客户ID';
COMMENT ON COLUMN saas_invoice.period_month IS '账单月份';
COMMENT ON COLUMN saas_invoice.paid IS '是否已收款';
COMMENT ON COLUMN saas_invoice.paid_date IS '收款日期';
COMMENT ON COLUMN saas_ticket.ticket_id IS '工单ID';
COMMENT ON COLUMN saas_ticket.account_id IS '客户ID';
COMMENT ON COLUMN saas_ticket.category IS '工单类型';
COMMENT ON COLUMN saas_ticket.priority IS '优先级';
COMMENT ON COLUMN saas_ticket.created_at IS '创建时间';
COMMENT ON COLUMN saas_ticket.resolved_at IS '解决时间';
