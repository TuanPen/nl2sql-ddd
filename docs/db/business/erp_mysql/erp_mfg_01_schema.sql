-- 制造业 ERP 示例库 · 01 表结构 (DDL)

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS `erp_mfg`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

USE `erp_mfg`;

-- 一、系统与基础主数据

-- 1. sys_user 用户（精简版，仅为逻辑外键提供落点，实际项目请对接统一权限中心）
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID，主键',
  `user_no`     VARCHAR(32)     NOT NULL                COMMENT '员工工号，业务唯一标识',
  `user_name`   VARCHAR(64)     NOT NULL                COMMENT '姓名',
  `dept_name`   VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '所属部门名称',
  `post_name`   VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '岗位名称',
  `status`      TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=在职 0=离职',
  `create_by`   BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`   BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`    TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_no` (`user_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统用户（精简）';

-- 2. md_warehouse 仓库
DROP TABLE IF EXISTS `md_warehouse`;
CREATE TABLE `md_warehouse` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '仓库ID，主键',
  `warehouse_code` VARCHAR(20)     NOT NULL                COMMENT '仓库编码，业务唯一标识，如 WH-RM01',
  `warehouse_name` VARCHAR(64)     NOT NULL                COMMENT '仓库名称',
  `warehouse_type` TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '仓库类型：1=原材料仓 2=半成品仓 3=成品仓 4=不良品仓 5=委外仓 6=线边仓',
  `plant_code`     VARCHAR(20)     NOT NULL DEFAULT ''     COMMENT '所属工厂编码（多工厂场景使用）',
  `manager_id`     BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '仓库负责人ID，逻辑外键 -> sys_user.id',
  `allow_negative` TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否允许负库存：0=否 1=是（车间线边仓常允许）',
  `status`         TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=启用 0=停用',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_warehouse_code` (`warehouse_code`),
  KEY `idx_warehouse_type` (`warehouse_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库档案';

-- 3. md_material_category 物料分类（树形，自引用）
DROP TABLE IF EXISTS `md_material_category`;
CREATE TABLE `md_material_category` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '分类ID，主键',
  `category_code` VARCHAR(32)     NOT NULL                COMMENT '分类编码，业务唯一标识，如 CAT-RM',
  `category_name` VARCHAR(64)     NOT NULL                COMMENT '分类名称',
  `parent_id`     BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '父分类ID，逻辑外键 -> md_material_category.id（0=根节点）',
  `cat_level`     TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '层级：1=一级 2=二级 3=三级',
  `sort_no`       INT             NOT NULL DEFAULT 0      COMMENT '同级排序号，越小越前',
  `status`        TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=启用 0=停用',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`      TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_category_code` (`category_code`),
  KEY `idx_parent_id` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='物料分类（树形）';

-- 4. md_customer 客户档案
DROP TABLE IF EXISTS `md_customer`;
CREATE TABLE `md_customer` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '客户ID，主键',
  `customer_code`  VARCHAR(20)     NOT NULL                COMMENT '客户编码，业务唯一标识，如 CUS-1001',
  `customer_name`  VARCHAR(128)    NOT NULL                COMMENT '客户全称（开票名称）',
  `short_name`     VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '客户简称',
  `customer_level` CHAR(1)         NOT NULL DEFAULT 'C'    COMMENT '客户等级：A=战略 B=重点 C=普通',
  `contact_name`   VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '主要联系人',
  `contact_phone`  VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '联系电话',
  `email`          VARCHAR(128)    NOT NULL DEFAULT ''     COMMENT '电子邮箱',
  `tax_no`         VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '纳税人识别号（开票用）',
  `region`         VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '所属区域，如 华东',
  `settle_type`    TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '结算方式：1=月结30天 2=月结60天 3=现款现货 4=预付30% 5=货到付款',
  `credit_days`    SMALLINT UNSIGNED NOT NULL DEFAULT 30   COMMENT '账期天数',
  `credit_limit`   DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '信用额度（元），0=不控制',
  `salesman_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '归属业务员ID，逻辑外键 -> sys_user.id',
  `status`         TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=合作中 0=已停用',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_customer_code` (`customer_code`),
  KEY `idx_customer_name` (`customer_name`),
  KEY `idx_salesman` (`salesman_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户档案';

-- 5. md_supplier 供应商档案
DROP TABLE IF EXISTS `md_supplier`;
CREATE TABLE `md_supplier` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '供应商ID，主键',
  `supplier_code`   VARCHAR(20)     NOT NULL                COMMENT '供应商编码，业务唯一标识，如 SUP-2001',
  `supplier_name`   VARCHAR(128)    NOT NULL                COMMENT '供应商全称',
  `short_name`      VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '供应商简称',
  `supplier_type`   TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '供应商类型：1=原材料 2=外协加工 3=辅料耗材 4=设备备件',
  `contact_name`    VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '主要联系人',
  `contact_phone`   VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '联系电话',
  `tax_no`          VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '纳税人识别号',
  `settle_type`     TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '结算方式：1=月结30天 2=月结60天 3=现款现货 4=预付 5=货到付款',
  `credit_days`     SMALLINT UNSIGNED NOT NULL DEFAULT 30   COMMENT '账期天数',
  `lead_time_days`  SMALLINT UNSIGNED NOT NULL DEFAULT 7    COMMENT '平均交货周期（天），MRP 提前期参数',
  `quality_level`   CHAR(1)         NOT NULL DEFAULT 'B'    COMMENT '质量等级：A=优 B=良 C=合格',
  `qualified`       TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '是否合格供方：1=是 0=否（0 时禁止下单）',
  `status`          TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=合作中 0=已停用',
  `remark`          VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`        TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_supplier_code` (`supplier_code`),
  KEY `idx_supplier_name` (`supplier_name`),
  KEY `idx_supplier_type` (`supplier_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商档案';

-- 6. md_material 物料主数据（成品/半成品/原材料/辅料/包装物统一在此）
DROP TABLE IF EXISTS `md_material`;
CREATE TABLE `md_material` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '物料ID，主键，全系统物料唯一标识',
  `material_code`    VARCHAR(32)     NOT NULL                COMMENT '物料编码，业务唯一标识，如 FG-1001',
  `material_name`    VARCHAR(128)    NOT NULL                COMMENT '物料名称',
  `spec`             VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '规格型号，如 R87-15 / Φ60 / M8x25',
  `material_type`    TINYINT UNSIGNED NOT NULL               COMMENT '物料类型：1=成品 2=半成品 3=原材料 4=辅料 5=包装物 6=虚拟件',
  `category_id`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '物料分类ID，逻辑外键 -> md_material_category.id',
  `base_unit`        VARCHAR(16)     NOT NULL DEFAULT '件'   COMMENT '基本计量单位：件/套/台/kg/L/m',
  `std_cost`         DECIMAL(18,6)   NOT NULL DEFAULT 0.000000 COMMENT '标准成本单价（元），成本核算基准',
  `safety_stock`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '安全库存，低于此值触发 MRP 补货建议',
  `is_batch_manage`  TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否批次管理：1=是 0=否（启用后出入库必须带批次号）',
  `is_serial_manage` TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否序列号管理：1=是 0=否',
  `shelf_life_days`  SMALLINT UNSIGNED NOT NULL DEFAULT 0    COMMENT '保质期天数，0=不限',
  `default_warehouse_id` BIGINT UNSIGNED NOT NULL DEFAULT 0  COMMENT '默认出入库仓库ID，逻辑外键 -> md_warehouse.id',
  `default_supplier_id`  BIGINT UNSIGNED NOT NULL DEFAULT 0  COMMENT '默认供应商ID，逻辑外键 -> md_supplier.id（采购件使用）',
  `drawing_no`       VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '图号/工艺卡号',
  `weight_kg`        DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '单件重量（kg），用于运费与装箱计算',
  `status`           TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=启用 0=停用 2=冻结（冻结后不可下单/投产）',
  `remark`           VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`        BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`        BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`         TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_material_code` (`material_code`),
  KEY `idx_material_name` (`material_name`),
  KEY `idx_type_category` (`material_type`,`category_id`),
  KEY `idx_default_warehouse` (`default_warehouse_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='物料主数据';

-- 7. md_process 工序主数据
DROP TABLE IF EXISTS `md_process`;
CREATE TABLE `md_process` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工序ID，主键',
  `process_code`  VARCHAR(32)     NOT NULL                COMMENT '工序编码，业务唯一标识，如 OP-CNC',
  `process_name`  VARCHAR(64)     NOT NULL                COMMENT '工序名称，如 车削 / 滚齿 / 装配',
  `process_type`  TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '工序类型：1=加工 2=装配 3=检验 4=包装 5=热处理',
  `std_hour`      DECIMAL(10,4)   NOT NULL DEFAULT 0.0000 COMMENT '标准工时（小时/件），用于排产与人工成本',
  `is_outsource`  TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否委外工序：1=是 0=否（委外需生成委外订单）',
  `is_qc_point`   TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否质量控制点：1=是 0=否（必须录入检验结果才能流转）',
  `status`        TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=启用 0=停用',
  `remark`        VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`      TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_process_code` (`process_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工序主数据';

-- 二、BOM（物料清单）与工艺路线

-- 8. md_bom BOM 头（一个物料可有多个版本，同一物料同一版本唯一）
DROP TABLE IF EXISTS `md_bom`;
CREATE TABLE `md_bom` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'BOM ID，主键',
  `bom_code`       VARCHAR(32)     NOT NULL                COMMENT 'BOM 编码，业务唯一标识，如 BOM-FG1001-V1',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '父件物料ID，逻辑外键 -> md_material.id（成品或半成品）',
  `version`        VARCHAR(16)     NOT NULL DEFAULT 'V1.0' COMMENT 'BOM 版本号，如 V1.0 / V2.1',
  `bom_type`       TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT 'BOM 类型：1=正式生产 BOM 2=试制 BOM 3=替代 BOM 4=客户专用 BOM',
  `base_qty`       DECIMAL(18,4)   NOT NULL DEFAULT 1.0000 COMMENT '基准数量：BOM 行用量对应的父件数量（通常为 1）',
  `effective_date` DATE            NOT NULL                COMMENT '生效日期',
  `expire_date`    DATE            DEFAULT NULL            COMMENT '失效日期，NULL=永久有效',
  `status`         TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=已生效 0=已停用 2=待审核',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bom_code` (`bom_code`),
  UNIQUE KEY `uk_material_version` (`material_id`,`version`),
  KEY `idx_material_effective` (`material_id`,`status`,`effective_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='BOM 头（物料清单版本）';

-- 9. md_bom_line BOM 行（子件明细）
DROP TABLE IF EXISTS `md_bom_line`;
CREATE TABLE `md_bom_line` (
  `id`                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'BOM 行ID，主键',
  `bom_id`               BIGINT UNSIGNED NOT NULL                COMMENT 'BOM 头ID，逻辑外键 -> md_bom.id',
  `line_no`              INT             NOT NULL                COMMENT '行号，同一 BOM 内唯一，建议按 10/20/30 步进便于插行',
  `component_material_id` BIGINT UNSIGNED NOT NULL               COMMENT '子件物料ID，逻辑外键 -> md_material.id',
  `qty_per`              DECIMAL(18,6)   NOT NULL                COMMENT '单位用量：每 1 个基准父件所需子件数量（按子件基本单位）',
  `loss_rate`            DECIMAL(8,6)    NOT NULL DEFAULT 0.000000 COMMENT '损耗率，小数形式，0.010000 表示 1%（实际需求 = 用量 × (1+损耗率)）',
  `supply_type`          TINYINT UNSIGNED NOT NULL DEFAULT 2     COMMENT '供应方式：1=自制 2=采购 3=委外 4=虚拟件 5=倒冲（产线消耗后自动扣账）',
  `issue_type`           TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '领料方式：1=推式领料（先领后用） 2=倒冲领料（先用后扣）',
  `operation_no`         INT             NOT NULL DEFAULT 10     COMMENT '投料工序号，逻辑外键 -> md_routing_step.operation_no（与 routing_id 联合定位，标识该子件在哪道工序投入）',
  `effective_date`       DATE            NOT NULL                COMMENT '行级生效日期（支持同一父件不同子件切换时间点不同）',
  `expire_date`          DATE            DEFAULT NULL            COMMENT '行级失效日期，NULL=永久有效',
  `remark`               VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`             TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bom_line` (`bom_id`,`line_no`),
  KEY `idx_component_material` (`component_material_id`),
  KEY `idx_bom_material` (`bom_id`,`component_material_id`),
  CONSTRAINT `chk_bom_line_qty` CHECK (`qty_per` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='BOM 行（子件明细）';

-- 10. md_routing 工艺路线头
DROP TABLE IF EXISTS `md_routing`;
CREATE TABLE `md_routing` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工艺路线ID，主键',
  `routing_code`   VARCHAR(32)     NOT NULL                COMMENT '工艺路线编码，业务唯一标识，如 RT-FG1001-V1',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '适用物料ID，逻辑外键 -> md_material.id',
  `version`        VARCHAR(16)     NOT NULL DEFAULT 'V1.0' COMMENT '版本号',
  `effective_date` DATE            NOT NULL                COMMENT '生效日期',
  `expire_date`    DATE            DEFAULT NULL            COMMENT '失效日期，NULL=永久有效',
  `status`         TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=已生效 0=已停用 2=待审核',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_routing_code` (`routing_code`),
  UNIQUE KEY `uk_material_routing_version` (`material_id`,`version`),
  KEY `idx_routing_material` (`material_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工艺路线头';

-- 11. md_routing_step 工艺路线工序明细
DROP TABLE IF EXISTS `md_routing_step`;
CREATE TABLE `md_routing_step` (
  `id`                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工序行ID，主键',
  `routing_id`        BIGINT UNSIGNED NOT NULL                COMMENT '工艺路线ID，逻辑外键 -> md_routing.id',
  `operation_no`      INT             NOT NULL                COMMENT '工序号，同一路线内唯一，如 10/20/30（报工与投料均按此号定位）',
  `process_id`        BIGINT UNSIGNED NOT NULL                COMMENT '工序ID，逻辑外键 -> md_process.id',
  `work_center_code`  VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '工作中心编码（车间/产线/机台组），如 WC-CNC',
  `setup_hour`        DECIMAL(10,4)   NOT NULL DEFAULT 0.0000 COMMENT '准备工时（小时/批），换型调试耗时',
  `run_hour_per_unit` DECIMAL(10,4)   NOT NULL DEFAULT 0.0000 COMMENT '单件加工工时（小时/件）',
  `queue_hour`        DECIMAL(10,4)   NOT NULL DEFAULT 0.0000 COMMENT '排队等待工时（小时），用于排产缓冲',
  `is_outsource`      TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '是否委外：1=是 0=否',
  `outsource_supplier_id` BIGINT UNSIGNED NOT NULL DEFAULT 0  COMMENT '委外供应商ID，逻辑外键 -> md_supplier.id（is_outsource=1 时必填）',
  `status`            TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '状态：1=启用 0=停用',
  `remark`            VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`          TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_routing_operation` (`routing_id`,`operation_no`),
  KEY `idx_process_id` (`process_id`),
  KEY `idx_outsource_supplier` (`outsource_supplier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工艺路线工序明细';

-- 三、销售

-- 12. sd_sales_order 销售订单头
DROP TABLE IF EXISTS `sd_sales_order`;
CREATE TABLE `sd_sales_order` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '销售订单ID，主键',
  `order_no`       VARCHAR(32)     NOT NULL                COMMENT '销售订单号，业务唯一标识，如 SO-202610001',
  `customer_id`    BIGINT UNSIGNED NOT NULL                COMMENT '客户ID，逻辑外键 -> md_customer.id',
  `order_date`     DATE            NOT NULL                COMMENT '下单日期',
  `delivery_date`  DATE            NOT NULL                COMMENT '客户要求交货日期（承诺日期）',
  `sale_type`      TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '销售类型：1=内销 2=外销 3=样品 4=售后备件',
  `currency`       CHAR(3)         NOT NULL DEFAULT 'CNY'  COMMENT '币种：CNY/USD/EUR',
  `exchange_rate`  DECIMAL(12,6)   NOT NULL DEFAULT 1.000000 COMMENT '汇率（对本位币 CNY），1 表示无外币换算',
  `total_amount`   DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '订单含税总金额（原币）',
  `tax_amount`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '税额合计（原币）',
  `net_amount`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '不含税金额合计（原币）',
  `settle_type`    TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '结算方式：1=月结30天 2=月结60天 3=现款现货 4=预付30% 5=货到付款',
  `credit_days`    SMALLINT UNSIGNED NOT NULL DEFAULT 30   COMMENT '账期天数（签约时冻结，不随客户档案后续变更）',
  `order_status`   TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '订单状态：1=草稿 2=已审核 3=部分发货 4=已发货 5=已关闭 6=已取消',
  `salesman_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '业务员ID，逻辑外键 -> sys_user.id',
  `delivery_addr`  VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '收货地址',
  `audit_by`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '审核人ID，逻辑外键 -> sys_user.id',
  `audit_time`     DATETIME        DEFAULT NULL            COMMENT '审核时间，NULL=未审核',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_so_no` (`order_no`),
  KEY `idx_customer_date` (`customer_id`,`order_date`),
  KEY `idx_so_status_date` (`order_status`,`order_date`),
  KEY `idx_delivery_date` (`delivery_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销售订单头';

-- 13. sd_sales_order_line 销售订单行
DROP TABLE IF EXISTS `sd_sales_order_line`;
CREATE TABLE `sd_sales_order_line` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '订单行ID，主键',
  `order_id`       BIGINT UNSIGNED NOT NULL                COMMENT '销售订单ID，逻辑外键 -> sd_sales_order.id',
  `line_no`        INT             NOT NULL                COMMENT '行号，同一订单内唯一',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '物料ID，逻辑外键 -> md_material.id',
  `order_qty`      DECIMAL(18,4)   NOT NULL                COMMENT '订单数量（物料基本单位）',
  `delivered_qty`  DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '已发货数量，发货过账时累加',
  `unit_price`     DECIMAL(18,6)   NOT NULL                COMMENT '含税单价（原币）',
  `tax_rate`       DECIMAL(8,6)    NOT NULL DEFAULT 0.130000 COMMENT '税率，0.130000 表示 13%',
  `amount`         DECIMAL(18,4)   NOT NULL                COMMENT '含税金额 = order_qty × unit_price',
  `tax_amount`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '本行税额',
  `net_amount`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '本行不含税金额',
  `delivery_date`  DATE            NOT NULL                COMMENT '本行要求交货日期（允许与订单头不同，支持分批交货）',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sol_line` (`order_id`,`line_no`),
  KEY `idx_sol_material` (`material_id`),
  KEY `idx_sol_delivery` (`delivery_date`),
  CONSTRAINT `chk_sol_qty` CHECK (`order_qty` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销售订单行';

-- 四、采购

-- 14. pu_purchase_order 采购订单头
DROP TABLE IF EXISTS `pu_purchase_order`;
CREATE TABLE `pu_purchase_order` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '采购订单ID，主键',
  `order_no`       VARCHAR(32)     NOT NULL                COMMENT '采购订单号，业务唯一标识，如 PO-202610001',
  `supplier_id`    BIGINT UNSIGNED NOT NULL                COMMENT '供应商ID，逻辑外键 -> md_supplier.id',
  `order_date`     DATE            NOT NULL                COMMENT '下单日期',
  `expected_date`  DATE            NOT NULL                COMMENT '预计到货日期（承诺交期）',
  `purchase_type`  TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '采购类型：1=标准采购 2=委外加工 3=紧急采购 4=备件采购',
  `source_type`    TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '需求来源：1=手工请购 2=MRP 运算 3=销售订单直采 4=安全库存补货',
  `currency`       CHAR(3)         NOT NULL DEFAULT 'CNY'  COMMENT '币种',
  `exchange_rate`  DECIMAL(12,6)   NOT NULL DEFAULT 1.000000 COMMENT '汇率',
  `total_amount`   DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '含税总金额',
  `tax_amount`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '税额合计',
  `order_status`   TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '订单状态：1=草稿 2=已审核 3=部分到货 4=已到货 5=已关闭 6=已取消',
  `buyer_id`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '采购员ID，逻辑外键 -> sys_user.id',
  `audit_by`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '审核人ID，逻辑外键 -> sys_user.id',
  `audit_time`     DATETIME        DEFAULT NULL            COMMENT '审核时间',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_po_no` (`order_no`),
  KEY `idx_supplier_date` (`supplier_id`,`order_date`),
  KEY `idx_po_status` (`order_status`,`expected_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购订单头';

-- 15. pu_purchase_order_line 采购订单行
DROP TABLE IF EXISTS `pu_purchase_order_line`;
CREATE TABLE `pu_purchase_order_line` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '采购订单行ID，主键',
  `order_id`       BIGINT UNSIGNED NOT NULL                COMMENT '采购订单ID，逻辑外键 -> pu_purchase_order.id',
  `line_no`        INT             NOT NULL                COMMENT '行号，同一订单内唯一',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '物料ID，逻辑外键 -> md_material.id',
  `order_qty`      DECIMAL(18,4)   NOT NULL                COMMENT '采购数量',
  `received_qty`   DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '已收货数量，到货过账时累加',
  `unit_price`     DECIMAL(18,6)   NOT NULL                COMMENT '含税单价',
  `tax_rate`       DECIMAL(8,6)    NOT NULL DEFAULT 0.130000 COMMENT '税率',
  `amount`         DECIMAL(18,4)   NOT NULL                COMMENT '含税金额',
  `expected_date`  DATE            NOT NULL                COMMENT '本行预计到货日期',
  `warehouse_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '收货仓库ID，逻辑外键 -> md_warehouse.id',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`       TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pol_line` (`order_id`,`line_no`),
  KEY `idx_pol_material` (`material_id`),
  CONSTRAINT `chk_pol_qty` CHECK (`order_qty` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购订单行';

-- 五、生产

-- 16. mf_work_order 生产工单
DROP TABLE IF EXISTS `mf_work_order`;
CREATE TABLE `mf_work_order` (
  `id`                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工单ID，主键',
  `work_order_no`      VARCHAR(32)     NOT NULL                COMMENT '生产工单号，业务唯一标识，如 WO-202610001',
  `material_id`        BIGINT UNSIGNED NOT NULL                COMMENT '产出物料ID，逻辑外键 -> md_material.id（成品或半成品）',
  `bom_id`             BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '采用的BOM ID，逻辑外键 -> md_bom.id（工单下达时快照，不随BOM改版变化）',
  `routing_id`         BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '采用的工艺路线ID，逻辑外键 -> md_routing.id',
  `plan_qty`           DECIMAL(18,4)   NOT NULL                COMMENT '计划生产数量',
  `completed_qty`      DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '已完工入库数量（合格品）',
  `scrap_qty`          DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '报废数量',
  `plan_start_time`    DATETIME        NOT NULL                COMMENT '计划开工时间',
  `plan_end_time`      DATETIME        NOT NULL                COMMENT '计划完工时间',
  `actual_start_time`  DATETIME        DEFAULT NULL            COMMENT '实际开工时间',
  `actual_end_time`    DATETIME        DEFAULT NULL            COMMENT '实际完工时间',
  `work_order_type`    TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '工单类型：1=量产 2=返工 3=试制 4=拆解',
  `source_type`        TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '来源类型：1=销售订单 2=库存备货 3=MRP运算 4=手工创建',
  `source_order_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '源单ID，逻辑外键 -> sd_sales_order.id（source_type=1 时有效）',
  `source_line_id`     BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '源单行ID，逻辑外键 -> sd_sales_order_line.id',
  `in_warehouse_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '完工入库仓库ID，逻辑外键 -> md_warehouse.id',
  `wo_status`          TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '工单状态：1=已创建 2=已下达 3=生产中 4=已完工 5=已关闭 6=已取消',
  `priority`           TINYINT UNSIGNED NOT NULL DEFAULT 5     COMMENT '优先级：1=最高 … 9=最低，排产时使用',
  `workshop_code`      VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '生产车间编码',
  `remark`             VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`          BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`          BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`           TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wo_no` (`work_order_no`),
  KEY `idx_wo_material_status` (`material_id`,`wo_status`),
  KEY `idx_wo_source` (`source_order_id`,`source_line_id`),
  KEY `idx_wo_plan_time` (`plan_start_time`,`plan_end_time`),
  KEY `idx_wo_status_priority` (`wo_status`,`priority`),
  CONSTRAINT `chk_wo_qty` CHECK (`plan_qty` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='生产工单';

-- 17. mf_work_order_material 工单用料（BOM 展开后的领料需求）
DROP TABLE IF EXISTS `mf_work_order_material`;
CREATE TABLE `mf_work_order_material` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工单用料行ID，主键',
  `work_order_id`   BIGINT UNSIGNED NOT NULL                COMMENT '生产工单ID，逻辑外键 -> mf_work_order.id',
  `line_no`         INT             NOT NULL                COMMENT '行号，同一工单内唯一',
  `material_id`     BIGINT UNSIGNED NOT NULL                COMMENT '子件物料ID，逻辑外键 -> md_material.id',
  `required_qty`    DECIMAL(18,4)   NOT NULL                COMMENT '需求量 = BOM单位用量 × 工单数量 × (1+损耗率)',
  `issued_qty`      DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '已领料数量',
  `returned_qty`    DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '已退料数量',
  `warehouse_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '发料仓库ID，逻辑外键 -> md_warehouse.id',
  `operation_no`    INT             NOT NULL DEFAULT 10     COMMENT '投料工序号，逻辑外键 -> md_routing_step.operation_no',
  `issue_status`    TINYINT UNSIGNED NOT NULL DEFAULT 1     COMMENT '领料状态：1=未领料 2=部分领料 3=已领完',
  `remark`          VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`        TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wom_line` (`work_order_id`,`line_no`),
  KEY `idx_wom_material` (`material_id`),
  KEY `idx_wom_issue_status` (`work_order_id`,`issue_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工单用料（领料需求）';

-- 18. mf_work_report 工序报工（可多次报工，同一工序可能多行）
DROP TABLE IF EXISTS `mf_work_report`;
CREATE TABLE `mf_work_report` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '报工记录ID，主键',
  `work_order_id`    BIGINT UNSIGNED NOT NULL                COMMENT '生产工单ID，逻辑外键 -> mf_work_order.id',
  `operation_no`     INT             NOT NULL                COMMENT '工序号，逻辑外键 -> md_routing_step.operation_no（与工单 routing_id 联合定位工序）',
  `process_id`       BIGINT UNSIGNED NOT NULL                COMMENT '工序ID，逻辑外键 -> md_process.id（冗余存储，避免查询时再联工艺表）',
  `report_qty`       DECIMAL(18,4)   NOT NULL                COMMENT '本次报工数量（加工数量，含报废）',
  `qualified_qty`    DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '本次合格数量',
  `scrap_qty`        DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '本次报废数量（应等于 report_qty - qualified_qty，由应用层校验）',
  `start_time`       DATETIME        NOT NULL                COMMENT '本次加工开始时间',
  `end_time`         DATETIME        NOT NULL                COMMENT '本次加工结束时间',
  `work_hour`        DECIMAL(10,4)   NOT NULL DEFAULT 0.0000 COMMENT '实际工时（小时），用于人工成本与效率分析',
  `operator_id`      BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '操作工ID，逻辑外键 -> sys_user.id',
  `equipment_code`   VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '设备/机台编码',
  `report_time`      DATETIME        NOT NULL                COMMENT '报工提交时间',
  `remark`           VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_by`        BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '创建人ID，逻辑外键 -> sys_user.id',
  `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`        BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '更新人ID，逻辑外键 -> sys_user.id',
  `update_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag`         TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '逻辑删除：0=正常 1=已删除',
  PRIMARY KEY (`id`),
  KEY `idx_wr_wo_operation` (`work_order_id`,`operation_no`),
  KEY `idx_wr_operator_time` (`operator_id`,`report_time`),
  KEY `idx_wr_process_time` (`process_id`,`report_time`),
  CONSTRAINT `chk_wr_qty` CHECK (`report_qty` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工序报工记录';

-- 六、库存

-- 19. inv_stock 库存余额（仓库 + 物料 + 批次 唯一；有批次管理时 batch_no 为真实批次）
DROP TABLE IF EXISTS `inv_stock`;
CREATE TABLE `inv_stock` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '库存ID，主键',
  `warehouse_id`   BIGINT UNSIGNED NOT NULL                COMMENT '仓库ID，逻辑外键 -> md_warehouse.id',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '物料ID，逻辑外键 -> md_material.id',
  `batch_no`       VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '批次号，无批次管理时为空串',
  `qty`            DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '现存量（基本单位）',
  `locked_qty`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '锁定量（已分配待出库，如已审核未发货的订单占用）',
  `available_qty`  DECIMAL(18,4)   GENERATED ALWAYS AS (`qty` - `locked_qty`) STORED COMMENT '可用量，生成列 = 现存量 - 锁定量（MySQL 5.7+ 支持，始终由数据库保证一致）',
  `unit_cost`      DECIMAL(18,6)   NOT NULL DEFAULT 0.000000 COMMENT '移动加权平均单位成本',
  `amount`         DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '库存金额 = qty × unit_cost',
  `last_in_time`   DATETIME        DEFAULT NULL            COMMENT '最近入库时间',
  `last_out_time`  DATETIME        DEFAULT NULL            COMMENT '最近出库时间',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `version`        INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '乐观锁版本号，扣减库存时 where version=? 防并发超卖',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_stock_wh_mat_batch` (`warehouse_id`,`material_id`,`batch_no`),
  KEY `idx_stock_material` (`material_id`),
  KEY `idx_stock_available` (`material_id`,`available_qty`),
  CONSTRAINT `chk_stock_qty` CHECK (`qty` >= 0),
  CONSTRAINT `chk_stock_locked` CHECK (`locked_qty` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存余额（按仓库+物料+批次）';

-- 20. inv_stock_txn 库存流水（只追加不修改，是库存余额的审计依据）
DROP TABLE IF EXISTS `inv_stock_txn`;
CREATE TABLE `inv_stock_txn` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '流水ID，主键',
  `txn_no`         VARCHAR(32)     NOT NULL                COMMENT '流水号，业务唯一标识，如 TXN-202610050001',
  `txn_type`       TINYINT UNSIGNED NOT NULL                COMMENT '业务类型：1=采购入库 2=销售出库 3=生产入库 4=生产领料 5=生产退料 6=调拨入 7=调拨出 8=盘盈 9=盘亏 10=其他入库 11=其他出库',
  `warehouse_id`   BIGINT UNSIGNED NOT NULL                COMMENT '仓库ID，逻辑外键 -> md_warehouse.id',
  `material_id`    BIGINT UNSIGNED NOT NULL                COMMENT '物料ID，逻辑外键 -> md_material.id',
  `batch_no`       VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '批次号，无批次管理时为空串',
  `qty`            DECIMAL(18,4)   NOT NULL                COMMENT '变动数量：正数=入库，负数=出库',
  `before_qty`     DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '变动前结存数量',
  `after_qty`      DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '变动后结存数量，应满足 before_qty + qty = after_qty',
  `unit_cost`      DECIMAL(18,6)   NOT NULL DEFAULT 0.000000 COMMENT '本次变动单位成本（移动加权后）',
  `amount`         DECIMAL(18,4)   NOT NULL DEFAULT 0.0000 COMMENT '本次变动金额 = qty × unit_cost',
  `biz_type`       VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '来源单据类型，如 SALES_ORDER / PURCHASE_ORDER / WORK_ORDER',
  `biz_no`         VARCHAR(32)     NOT NULL DEFAULT ''     COMMENT '来源单据号，与 biz_type 联合定位来源单',
  `biz_id`         BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '来源单据主键ID（多态关联，具体表由 biz_type 决定）',
  `biz_line_no`    INT             NOT NULL DEFAULT 0      COMMENT '来源单据行号',
  `txn_time`       DATETIME        NOT NULL                COMMENT '业务发生时间（非入库时间，按业务时间记账）',
  `operator_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '经办人ID，逻辑外键 -> sys_user.id',
  `remark`         VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '备注',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_txn_no` (`txn_no`),
  KEY `idx_txn_material_time` (`material_id`,`txn_time`),
  KEY `idx_txn_warehouse_time` (`warehouse_id`,`txn_time`),
  KEY `idx_txn_biz` (`biz_type`,`biz_no`),
  KEY `idx_txn_type_time` (`txn_type`,`txn_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存流水（只追加）';

SET FOREIGN_KEY_CHECKS = 1;

-- DDL 结束。
