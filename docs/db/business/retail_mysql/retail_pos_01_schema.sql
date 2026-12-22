-- 零售 POS 业务库（MySQL）：连锁便利店的门店销售明细

DROP DATABASE IF EXISTS retail_pos;
CREATE DATABASE retail_pos DEFAULT CHARACTER SET utf8mb4;
USE retail_pos;

-- 维度
CREATE TABLE pos_store (
    store_id     INT PRIMARY KEY COMMENT '门店ID',
    store_name   VARCHAR(64)  NOT NULL COMMENT '门店名称',
    city         VARCHAR(32)  NOT NULL COMMENT '城市',
    region       VARCHAR(16)  NOT NULL COMMENT '大区',
    open_date    DATE         NOT NULL COMMENT '开业日期',
    area_sqm     DECIMAL(8,1) NOT NULL COMMENT '营业面积',
    status       VARCHAR(8)   NOT NULL COMMENT '营业状态'
) COMMENT '门店';

CREATE TABLE pos_category (
    category_id   INT PRIMARY KEY COMMENT '品类ID',
    category_name VARCHAR(32) NOT NULL COMMENT '品类名称',
    parent_id     INT NULL COMMENT '上级品类ID'
) COMMENT '商品品类（两级）';

CREATE TABLE pos_product (
    product_id   INT PRIMARY KEY COMMENT '商品ID',
    product_name VARCHAR(64)  NOT NULL COMMENT '商品名称',
    category_id  INT          NOT NULL COMMENT '品类ID',
    barcode      VARCHAR(20)  NOT NULL COMMENT '条码',
    unit_cost    DECIMAL(10,2) NOT NULL COMMENT '成本价',
    unit_price   DECIMAL(10,2) NOT NULL COMMENT '标准售价',
    status       VARCHAR(8)   NOT NULL COMMENT '商品状态',
    KEY idx_prod_cat (category_id)
) COMMENT '商品';

CREATE TABLE pos_member (
    member_id    INT PRIMARY KEY COMMENT '会员ID',
    member_name  VARCHAR(32) NOT NULL COMMENT '会员姓名',
    phone_tail   VARCHAR(4)  NOT NULL COMMENT '手机尾号',
    level        VARCHAR(8)  NOT NULL COMMENT '会员等级',
    join_date    DATE        NOT NULL COMMENT '入会日期',
    points       INT         NOT NULL DEFAULT 0 COMMENT '积分余额'
) COMMENT '会员';

-- 事实
CREATE TABLE pos_sale (
    sale_id      BIGINT PRIMARY KEY COMMENT '销售ID',
    receipt_no   VARCHAR(24) NOT NULL COMMENT '小票号',
    store_id     INT         NOT NULL COMMENT '门店ID',
    member_id    INT         NULL COMMENT '会员ID',
    sale_date    DATE        NOT NULL COMMENT '销售日期',
    sale_time    TIME        NOT NULL COMMENT '销售时刻',
    item_count   INT         NOT NULL COMMENT '商品件数',
    gross_amount DECIMAL(12,2) NOT NULL COMMENT '折前金额',
    discount_amount DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '优惠金额',
    total_amount DECIMAL(12,2) NOT NULL COMMENT '实收金额',
    pay_method   VARCHAR(16) NOT NULL COMMENT '支付方式',
    KEY idx_sale_date (sale_date),
    KEY idx_sale_store (store_id),
    UNIQUE KEY uk_receipt (receipt_no)
) COMMENT '销售订单头';

CREATE TABLE pos_sale_item (
    item_id      BIGINT PRIMARY KEY COMMENT '明细ID',
    sale_id      BIGINT NOT NULL COMMENT '销售ID',
    product_id   INT    NOT NULL COMMENT '商品ID',
    qty          INT    NOT NULL COMMENT '数量',
    unit_price   DECIMAL(10,2) NOT NULL COMMENT '成交单价',
    discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '行优惠金额',
    amount       DECIMAL(12,2) NOT NULL COMMENT '行金额',
    KEY idx_item_sale (sale_id),
    KEY idx_item_prod (product_id)
) COMMENT '销售明细';

CREATE TABLE pos_refund (
    refund_id    BIGINT PRIMARY KEY COMMENT '退货ID',
    sale_id      BIGINT NOT NULL COMMENT '原销售ID',
    refund_amount DECIMAL(12,2) NOT NULL COMMENT '退货金额',
    reason       VARCHAR(32) NOT NULL COMMENT '退货原因',
    refund_date  DATE NOT NULL COMMENT '退货日期',
    KEY idx_refund_date (refund_date)
) COMMENT '退货单（金额为正，业务上做销售额扣减）';
