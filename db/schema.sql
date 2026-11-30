-- =====================================================================
-- 社区生鲜预售履约系统 · 表结构 v1
-- MySQL 8.0 / InnoDB / utf8mb4
-- 约定：
--   1. 金额一律 BIGINT 存「分」，字段后缀 _cent，禁止用 DECIMAL 存钱
--   2. 重量一律 INT 存「克」，字段后缀 _g，禁止用浮点
--   3. 所有业务表带 created_at / updated_at，便于对账与排查
--   4. 表按阶段创建（见文件内 STAGE 注释），不要一次性全建
-- =====================================================================
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS fresh_mart DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE fresh_mart;

-- =====================================================================
-- STAGE A · 基础域（W2）
-- =====================================================================

DROP TABLE IF EXISTS pickup_point;
CREATE TABLE pickup_point (
  id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  name          VARCHAR(64)  NOT NULL COMMENT '自提点名称',
  community     VARCHAR(64)  NOT NULL COMMENT '所属小区',
  address       VARCHAR(255) NOT NULL COMMENT '详细地址',
  leader_name   VARCHAR(32)  NOT NULL COMMENT '团长姓名',
  leader_phone  VARCHAR(20)  NOT NULL COMMENT '团长电话',
  open_time     TIME         NOT NULL DEFAULT '08:00:00' COMMENT '开始营业',
  close_time    TIME         NOT NULL DEFAULT '21:00:00' COMMENT '结束营业',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0停用',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_community (community)
) ENGINE=InnoDB COMMENT='自提点';

DROP TABLE IF EXISTS sys_user;
CREATE TABLE sys_user (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  phone      VARCHAR(20) NOT NULL COMMENT '手机号（唯一登录凭证）',
  nickname   VARCHAR(32) NOT NULL DEFAULT '',
  password   VARCHAR(100) NOT NULL DEFAULT '' COMMENT 'BCrypt 密码哈希',
  avatar     VARCHAR(255) NOT NULL DEFAULT '',
  role       VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT 'USER=普通用户 ADMIN=运营',
  status     TINYINT     NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_phone (phone)
) ENGINE=InnoDB COMMENT='用户';

DROP TABLE IF EXISTS user_address;
CREATE TABLE user_address (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  user_id    BIGINT       NOT NULL,
  receiver   VARCHAR(32)  NOT NULL,
  phone      VARCHAR(20)  NOT NULL,
  community  VARCHAR(64)  NOT NULL,
  detail     VARCHAR(255) NOT NULL,
  point_id   BIGINT       NOT NULL COMMENT '默认关联自提点',
  is_default TINYINT      NOT NULL DEFAULT 0,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_user (user_id)
) ENGINE=InnoDB COMMENT='收货地址';

DROP TABLE IF EXISTS category;
CREATE TABLE category (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  parent_id  BIGINT      NOT NULL DEFAULT 0 COMMENT '0=一级类目',
  name       VARCHAR(32) NOT NULL,
  sort       INT         NOT NULL DEFAULT 0,
  status     TINYINT     NOT NULL DEFAULT 1,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_parent (parent_id)
) ENGINE=InnoDB COMMENT='类目';

DROP TABLE IF EXISTS supplier;
CREATE TABLE supplier (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  name       VARCHAR(64) NOT NULL COMMENT '供应商名称',
  contact    VARCHAR(32) NOT NULL DEFAULT '',
  phone      VARCHAR(20) NOT NULL DEFAULT '',
  loss_rate  INT         NOT NULL DEFAULT 5 COMMENT '默认损耗率(%)，采购量 = 预占量*(1+loss_rate)',
  status     TINYINT     NOT NULL DEFAULT 1,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB COMMENT='供应商';

DROP TABLE IF EXISTS product_spu;
CREATE TABLE product_spu (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  category_id BIGINT       NOT NULL,
  name        VARCHAR(128) NOT NULL,
  brand       VARCHAR(64)  NOT NULL DEFAULT '',
  origin      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产地',
  unit        VARCHAR(16)  NOT NULL DEFAULT '份' COMMENT '售卖单位',
  main_image  VARCHAR(255) NOT NULL DEFAULT '',
  description VARCHAR(1024) NOT NULL DEFAULT '',
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1上架 0下架',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_category (category_id)
) ENGINE=InnoDB COMMENT='商品SPU';

DROP TABLE IF EXISTS product_sku;
CREATE TABLE product_sku (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  spu_id        BIGINT       NOT NULL,
  name          VARCHAR(128) NOT NULL COMMENT '规格名，如 五花肉500g',
  spec          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '规格描述',
  est_weight_g  INT          NOT NULL COMMENT '标称重量(克)，称重差异以此为基准 W0',
  price_cent    BIGINT       NOT NULL COMMENT '售价(分)/份',
  supplier_id   BIGINT       NOT NULL,
  sort          INT          NOT NULL DEFAULT 0,
  status        TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_spu (spu_id),
  KEY idx_supplier (supplier_id)
) ENGINE=InnoDB COMMENT='商品SKU';

-- =====================================================================
-- STAGE B · 交易域（W3–W4）
-- =====================================================================

DROP TABLE IF EXISTS sale_order;
CREATE TABLE sale_order (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  order_no        VARCHAR(32)  NOT NULL COMMENT '业务单号',
  user_id         BIGINT       NOT NULL,
  point_id        BIGINT       NOT NULL COMMENT '自提点，一单只能一个点',
  sales_date      DATE         NOT NULL COMMENT '履约日（次日）',
  status          VARCHAR(24)  NOT NULL COMMENT 'PENDING_PAY/PAID/SORTING/SORTED/DELIVERING/ARRIVED/COMPLETED/PARTIAL_COMPLETED/CANCELLED/REFUNDING',
  item_amount_cent BIGINT      NOT NULL DEFAULT 0 COMMENT '商品金额',
  pay_amount_cent BIGINT       NOT NULL DEFAULT 0 COMMENT '实付金额',
  refund_amount_cent BIGINT    NOT NULL DEFAULT 0 COMMENT '已退金额',
  pay_time        DATETIME     NULL,
  expire_time     DATETIME     NOT NULL COMMENT '支付超时时间（创建+15min）',
  remark          VARCHAR(255) NOT NULL DEFAULT '',
  origin_order_no VARCHAR(32)  NULL COMMENT '补发单来源的原订单号；普通订单为 NULL',
  idempotent_key  VARCHAR(64)  NULL COMMENT '前端 requestId，防重复下单',
  version         INT          NOT NULL DEFAULT 0 COMMENT '乐观锁',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_no (order_no),
  UNIQUE KEY uk_idem (idempotent_key),
  KEY idx_user_status (user_id, status),
  KEY idx_sales_date_point (sales_date, point_id),
  KEY idx_expire (status, expire_time) COMMENT '扫描超时未支付订单'
) ENGINE=InnoDB COMMENT='订单';

DROP TABLE IF EXISTS sale_order_item;
CREATE TABLE sale_order_item (
  id             BIGINT      NOT NULL AUTO_INCREMENT,
  order_id       BIGINT      NOT NULL,
  sku_id         BIGINT      NOT NULL,
  sku_name       VARCHAR(128) NOT NULL COMMENT '下单快照',
  unit_price_cent BIGINT     NOT NULL,
  quantity       INT         NOT NULL,
  est_weight_g   INT         NOT NULL COMMENT '标称重量合计 W0',
  actual_weight_g INT        NULL COMMENT '称重后回填 W1',
  item_amount_cent BIGINT    NOT NULL,
  refund_cent    BIGINT      NOT NULL DEFAULT 0,
  status         VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/SHORTAGE/SUBSTITUTED/TO_SUBSTITUTE/RESHIPPED',
  reship_count   INT         NOT NULL DEFAULT 0 COMMENT '已补发次数（上限 1）',
  substitute_sku_id BIGINT   NULL COMMENT '替换后的 SKU',
  created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_order (order_id),
  KEY idx_sku_date (sku_id)
) ENGINE=InnoDB COMMENT='订单行（部分履约的最小单位）';

DROP TABLE IF EXISTS payment;
CREATE TABLE payment (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  pay_no      VARCHAR(32) NOT NULL COMMENT '支付单号',
  order_id    BIGINT      NOT NULL,
  channel     VARCHAR(16) NOT NULL COMMENT 'WECHAT/ALIPAY/MOCK',
  amount_cent BIGINT      NOT NULL,
  status      VARCHAR(16) NOT NULL COMMENT 'INIT/SUCCESS/FAILED/REFUNDED',
  trade_no    VARCHAR(64) NULL COMMENT '渠道流水号，回调幂等键',
  paid_at     DATETIME    NULL,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pay_no (pay_no),
  UNIQUE KEY uk_trade_no (trade_no),
  KEY idx_order (order_id)
) ENGINE=InnoDB COMMENT='支付流水';

DROP TABLE IF EXISTS order_status_log;
CREATE TABLE order_status_log (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  order_id   BIGINT      NOT NULL,
  from_status VARCHAR(24) NOT NULL,
  to_status  VARCHAR(24) NOT NULL,
  operator   VARCHAR(32) NOT NULL DEFAULT 'SYSTEM' COMMENT 'SYSTEM/USER/ADMIN',
  remark     VARCHAR(255) NOT NULL DEFAULT '',
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_order (order_id)
) ENGINE=InnoDB COMMENT='订单状态变更留痕（排查+对账依据）';

DROP TABLE IF EXISTS idempotent_record;
CREATE TABLE idempotent_record (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  biz_type     VARCHAR(32)  NOT NULL COMMENT 'ORDER/PAY/REFUND/...',
  idem_key     VARCHAR(128) NOT NULL COMMENT '幂等键',
  request_digest VARCHAR(64) NOT NULL DEFAULT '' COMMENT '请求摘要，防同键不同参',
  result_json  TEXT         NULL COMMENT '首次执行结果，重放直接返回',
  status       TINYINT      NOT NULL DEFAULT 0 COMMENT '0执行中 1成功 2失败',
  expire_at    DATETIME     NOT NULL COMMENT '过期时间（7天）',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_biz_key (biz_type, idem_key),
  KEY idx_expire (expire_at)
) ENGINE=InnoDB COMMENT='幂等表';

-- =====================================================================
-- STAGE C · 库存域（W3）
-- =====================================================================

DROP TABLE IF EXISTS stock_sku;
CREATE TABLE stock_sku (
  id           BIGINT   NOT NULL AUTO_INCREMENT,
  sales_date   DATE     NOT NULL COMMENT '按履约日维度库存',
  sku_id       BIGINT   NOT NULL,
  plan_qty     INT      NOT NULL DEFAULT 0 COMMENT '计划量（可售上限）',
  reserved_qty INT      NOT NULL DEFAULT 0 COMMENT '已预占',
  inbound_qty  INT      NOT NULL DEFAULT 0 COMMENT '实际到货',
  sorted_qty   INT      NOT NULL DEFAULT 0 COMMENT '已分拣',
  sold_qty     INT      NOT NULL DEFAULT 0 COMMENT '已签收',
  version      INT      NOT NULL DEFAULT 0,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_date_sku (sales_date, sku_id)
) ENGINE=InnoDB COMMENT='日库存（可售量 = plan_qty - reserved_qty）';

DROP TABLE IF EXISTS stock_reserve_log;
CREATE TABLE stock_reserve_log (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  sales_date   DATE        NOT NULL,
  sku_id       BIGINT      NOT NULL,
  order_id     BIGINT      NULL,
  change_qty   INT         NOT NULL COMMENT '正=占用 负=释放',
  change_type  VARCHAR(16) NOT NULL COMMENT 'RESERVE/RELEASE/DEDUCT/CORRECT',
  idem_key     VARCHAR(128) NOT NULL COMMENT '预占幂等键 orderId:skuId:type',
  remark       VARCHAR(255) NOT NULL DEFAULT '',
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_idem (idem_key),
  KEY idx_date_sku (sales_date, sku_id)
) ENGINE=InnoDB COMMENT='库存流水（DB 为准，Redis 可重建）';

-- =====================================================================
-- STAGE D · 集单与采购（W5）
-- =====================================================================

DROP TABLE IF EXISTS pickup_batch;
CREATE TABLE pickup_batch (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  batch_no   VARCHAR(32) NOT NULL,
  sales_date DATE        NOT NULL,
  point_id   BIGINT      NOT NULL,
  status     VARCHAR(16) NOT NULL COMMENT 'CREATED/PURCHASING/INBOUND/SORTING/SORTED/DELIVERING/FINISHED/ABNORMAL',
  order_count INT        NOT NULL DEFAULT 0,
  item_qty   INT         NOT NULL DEFAULT 0,
  closed_at  DATETIME    NULL,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_date_point (sales_date, point_id) COMMENT '同一天同一自提点只能有一个批次',
  UNIQUE KEY uk_batch_no (batch_no)
) ENGINE=InnoDB COMMENT='集单批次';

DROP TABLE IF EXISTS batch_item;
CREATE TABLE batch_item (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  batch_id      BIGINT NOT NULL,
  sku_id        BIGINT NOT NULL,
  order_qty     INT    NOT NULL COMMENT '预占数量',
  est_amount_cent BIGINT NOT NULL,
  shortage_qty  INT    NOT NULL DEFAULT 0 COMMENT '缺货数量',
  status        VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_batch_sku (batch_id, sku_id)
) ENGINE=InnoDB COMMENT='批次明细';

DROP TABLE IF EXISTS purchase_order;
CREATE TABLE purchase_order (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  po_no         VARCHAR(32) NOT NULL,
  sales_date    DATE        NOT NULL,
  supplier_id   BIGINT      NOT NULL,
  round_no      INT         NOT NULL DEFAULT 1 COMMENT '第几轮采购：1=截单首采，2+=补采',
  status        VARCHAR(16) NOT NULL COMMENT 'CREATED/SENT/RECEIVED/CLOSED',
  total_amount_cent BIGINT  NOT NULL DEFAULT 0 COMMENT '采购金额',
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_po_no (po_no),
  UNIQUE KEY uk_date_supplier_round (sales_date, supplier_id, round_no)
) ENGINE=InnoDB COMMENT='采购单';

DROP TABLE IF EXISTS purchase_order_item;
CREATE TABLE purchase_order_item (
  id           BIGINT NOT NULL AUTO_INCREMENT,
  po_id        BIGINT NOT NULL,
  sku_id       BIGINT NOT NULL,
  plan_qty     INT    NOT NULL COMMENT '计划采购量 = 预占量*(1+损耗率)',
  actual_qty   INT    NOT NULL DEFAULT 0 COMMENT '实到量',
  unit_cost_cent BIGINT NOT NULL DEFAULT 0,
  amount_cent  BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_po_sku (po_id, sku_id)
) ENGINE=InnoDB COMMENT='采购单明细';

-- =====================================================================
-- STAGE E · 到货验收（W6）
-- =====================================================================

DROP TABLE IF EXISTS inbound_order;
CREATE TABLE inbound_order (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  inbound_no  VARCHAR(32) NOT NULL,
  po_id       BIGINT      NOT NULL,
  supplier_id BIGINT      NOT NULL,
  status      VARCHAR(16) NOT NULL COMMENT 'CREATED/RECEIVING/DONE',
  received_at DATETIME    NULL,
  operator_id BIGINT      NOT NULL DEFAULT 0,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_inbound_no (inbound_no),
  KEY idx_po (po_id)
) ENGINE=InnoDB COMMENT='到货单';

DROP TABLE IF EXISTS inbound_item;
CREATE TABLE inbound_item (
  id          BIGINT NOT NULL AUTO_INCREMENT,
  inbound_id  BIGINT NOT NULL,
  sku_id      BIGINT NOT NULL,
  expect_qty  INT    NOT NULL,
  actual_qty  INT    NOT NULL,
  loss_qty    INT    NOT NULL DEFAULT 0 COMMENT '损耗量（运输损耗）',
  remark      VARCHAR(255) NOT NULL DEFAULT '',
  PRIMARY KEY (id),
  KEY idx_inbound (inbound_id)
) ENGINE=InnoDB COMMENT='到货明细（actual < expect 即触发缺货分配）';

-- =====================================================================
-- STAGE F · 分拣与称重（W7）
-- =====================================================================

DROP TABLE IF EXISTS sorting_task;
CREATE TABLE sorting_task (
  id             BIGINT      NOT NULL AUTO_INCREMENT,
  task_no        VARCHAR(32) NOT NULL,
  batch_id       BIGINT      NOT NULL,
  order_id       BIGINT      NOT NULL,
  order_item_id  BIGINT      NOT NULL,
  sku_id         BIGINT      NOT NULL,
  plan_qty       INT         NOT NULL,
  status         VARCHAR(16) NOT NULL COMMENT 'PENDING/DOING/DONE/SHORTAGE',
  assignee_id    BIGINT      NOT NULL DEFAULT 0,
  shortage_qty   INT         NOT NULL DEFAULT 0,
  started_at     DATETIME    NULL,
  finished_at    DATETIME    NULL,
  created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_task_no (task_no),
  KEY idx_batch_status (batch_id, status),
  KEY idx_assignee (assignee_id)
) ENGINE=InnoDB COMMENT='分拣任务（一个订单行一个任务）';

DROP TABLE IF EXISTS weigh_record;
CREATE TABLE weigh_record (
  id             BIGINT      NOT NULL AUTO_INCREMENT,
  task_id        BIGINT      NOT NULL,
  order_item_id  BIGINT      NOT NULL,
  est_weight_g   INT         NOT NULL COMMENT 'W0',
  actual_weight_g INT        NOT NULL COMMENT 'W1',
  diff_g         INT         NOT NULL COMMENT 'W1-W0',
  diff_rate_bp   INT         NOT NULL COMMENT '差异率，万分比（-1000 = -10%）',
  action         VARCHAR(16) NOT NULL COMMENT 'NONE/REFUND/SUPPLEMENT/MANUAL',
  refund_cent    BIGINT      NOT NULL DEFAULT 0,
  operator_id    BIGINT      NOT NULL DEFAULT 0,
  created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_item (order_item_id)
) ENGINE=InnoDB COMMENT='称重记录（差异金额的唯一计算依据）';

-- =====================================================================
-- STAGE G · 配送（W8）
-- =====================================================================

DROP TABLE IF EXISTS delivery_route;
CREATE TABLE delivery_route (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  name       VARCHAR(64) NOT NULL COMMENT '路线名称，如 城东1线',
  community_list VARCHAR(255) NOT NULL DEFAULT '' COMMENT '覆盖小区，逗号分隔',
  sort       INT         NOT NULL DEFAULT 0,
  status     TINYINT     NOT NULL DEFAULT 1,
  PRIMARY KEY (id)
) ENGINE=InnoDB COMMENT='配送路线';

DROP TABLE IF EXISTS delivery_order;
CREATE TABLE delivery_order (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  delivery_no   VARCHAR(32) NOT NULL,
  batch_id      BIGINT      NOT NULL,
  point_id      BIGINT      NOT NULL,
  route_id      BIGINT      NULL,
  driver_name   VARCHAR(32) NOT NULL DEFAULT '',
  driver_phone  VARCHAR(20) NOT NULL DEFAULT '',
  status        VARCHAR(16) NOT NULL COMMENT 'PENDING/ASSIGNED/LOADED/IN_TRANSIT/ARRIVED/SIGNED/EXCEPTION',
  plan_arrive_at DATETIME   NULL,
  arrived_at    DATETIME    NULL,
  signed_at     DATETIME    NULL,
  auto_signed   TINYINT     NOT NULL DEFAULT 0 COMMENT '1=超时自动签收',
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_delivery_no (delivery_no),
  KEY idx_batch (batch_id),
  KEY idx_status (status)
) ENGINE=InnoDB COMMENT='配送单';

DROP TABLE IF EXISTS delivery_status_log;
CREATE TABLE delivery_status_log (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  delivery_id BIGINT      NOT NULL,
  from_status VARCHAR(16) NOT NULL,
  to_status   VARCHAR(16) NOT NULL,
  operator    VARCHAR(32) NOT NULL DEFAULT 'SYSTEM',
  remark      VARCHAR(255) NOT NULL DEFAULT '',
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_delivery (delivery_id)
) ENGINE=InnoDB COMMENT='配送状态留痕';

-- =====================================================================
-- STAGE H · 售后与对账（W9）
-- =====================================================================

DROP TABLE IF EXISTS after_sale_order;
CREATE TABLE after_sale_order (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  as_no       VARCHAR(32) NOT NULL,
  order_id    BIGINT      NOT NULL,
  order_item_id BIGINT    NULL COMMENT '为空表示整单售后',
  user_id     BIGINT      NOT NULL,
  as_type     VARCHAR(16) NOT NULL COMMENT 'REFUND/SUBSTITUTE/QUALITY',
  reason      VARCHAR(255) NOT NULL DEFAULT '',
  amount_cent BIGINT      NOT NULL DEFAULT 0,
  idem_key    VARCHAR(64) NULL COMMENT '幂等键：requestId 或业务内容摘要（防连点）',
  status      VARCHAR(16) NOT NULL COMMENT 'INIT/AUDITING/APPROVED/REJECTED/PROCESSING/DONE',
  handle_remark VARCHAR(255) NOT NULL DEFAULT '',
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  handled_at  DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_as_no (as_no),
  UNIQUE KEY uk_idem_key (idem_key),
  KEY idx_order (order_id),
  KEY idx_user_status (user_id, status)
) ENGINE=InnoDB COMMENT='售后单';

DROP TABLE IF EXISTS refund_record;
CREATE TABLE refund_record (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  refund_no    VARCHAR(32) NOT NULL,
  after_sale_id BIGINT     NULL COMMENT '自动退款时为空',
  order_id     BIGINT      NOT NULL,
  source_type  VARCHAR(16) NULL COMMENT '来源: LATE_PAY 迟到支付 / DUPLICATE_PAY 重复支付 / AFTER_SALE 售后',
  source_no    VARCHAR(64) NULL COMMENT '来源单号（如 payNo），与 source_type 组成唯一键',
  amount_cent  BIGINT      NOT NULL,
  channel_trade_no VARCHAR(64) NULL COMMENT '渠道退款流水',
  status       VARCHAR(16) NOT NULL COMMENT 'INIT/PROCESSING/SUCCESS/FAILED',
  retry_count  INT         NOT NULL DEFAULT 0,
  remark       VARCHAR(255) NOT NULL DEFAULT '',
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_refund_no (refund_no),
  UNIQUE KEY uk_source (source_type, source_no),
  KEY idx_order (order_id)
) ENGINE=InnoDB COMMENT='退款流水（称重/缺货自动退款也走这里）';

DROP TABLE IF EXISTS settlement;
CREATE TABLE settlement (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  settlement_no VARCHAR(32) NOT NULL,
  sales_date    DATE        NOT NULL,
  point_id      BIGINT      NOT NULL,
  status        VARCHAR(16) NOT NULL COMMENT 'CREATED/CHECKING/MATCHED/DIFF/PROCESSED',
  order_amount_cent  BIGINT NOT NULL DEFAULT 0 COMMENT '应收',
  paid_amount_cent   BIGINT NOT NULL DEFAULT 0 COMMENT '实收',
  refund_amount_cent BIGINT NOT NULL DEFAULT 0 COMMENT '应退',
  diff_cent     BIGINT      NOT NULL DEFAULT 0 COMMENT '差额 = 应收 - 实收 + 应退',
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_date_point (sales_date, point_id),
  UNIQUE KEY uk_settlement_no (settlement_no)
) ENGINE=InnoDB COMMENT='对账单（按 履约日 × 自提点）';

DROP TABLE IF EXISTS settlement_item;
CREATE TABLE settlement_item (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  settlement_id BIGINT      NOT NULL,
  order_id      BIGINT      NOT NULL,
  order_amount_cent  BIGINT NOT NULL,
  paid_amount_cent   BIGINT NOT NULL,
  refund_amount_cent BIGINT NOT NULL,
  diff_cent     BIGINT      NOT NULL,
  diff_type     VARCHAR(24) NOT NULL DEFAULT 'NONE' COMMENT 'WEIGH/SHORTAGE/SUBSTITUTE/DELIVERY/PAY/NONE',
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_settlement (settlement_id),
  KEY idx_order (order_id)
) ENGINE=InnoDB COMMENT='对账明细（差额归因）';

-- =====================================================================
-- STAGE I · AI 客服（W10）
-- =====================================================================

DROP TABLE IF EXISTS ai_session;
CREATE TABLE ai_session (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  session_no  VARCHAR(32) NOT NULL,
  user_id     BIGINT      NOT NULL,
  order_hint  BIGINT      NULL COMMENT '当前咨询关联订单',
  summary     VARCHAR(1000) NOT NULL DEFAULT '' COMMENT '长会话滚动摘要：窗口外历史压缩后的要点',
  summary_upto_id BIGINT  NOT NULL DEFAULT 0 COMMENT '已被摘要覆盖的最后一条消息 id',
  status      VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/WAITING_HUMAN/CLOSED',
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_session_no (session_no),
  KEY idx_user (user_id)
) ENGINE=InnoDB COMMENT='AI 会话';

DROP TABLE IF EXISTS ai_message;
CREATE TABLE ai_message (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  session_id BIGINT      NOT NULL,
  role       VARCHAR(16) NOT NULL COMMENT 'user/assistant/tool',
  content    TEXT        NOT NULL,
  tool_calls JSON        NULL COMMENT '命中的工具及参数，用于评测',
  tokens     INT         NOT NULL DEFAULT 0,
  latency_ms INT         NOT NULL DEFAULT 0,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_session (session_id)
) ENGINE=InnoDB COMMENT='AI 消息（latency/tokens 用于报指标）';

DROP TABLE IF EXISTS ai_knowledge_doc;
CREATE TABLE ai_knowledge_doc (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  title      VARCHAR(128) NOT NULL,
  category   VARCHAR(32) NOT NULL COMMENT 'RULE/FAQ/AFTER_SALE/DELIVERY',
  content    TEXT        NOT NULL,
  version    INT         NOT NULL DEFAULT 1,
  status     TINYINT     NOT NULL DEFAULT 1,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_category (category)
) ENGINE=InnoDB COMMENT='知识库原文（切片入向量库）';

DROP TABLE IF EXISTS ai_eval_case;
CREATE TABLE ai_eval_case (
  id              BIGINT      NOT NULL AUTO_INCREMENT,
  question        VARCHAR(512) NOT NULL,
  expected_answer VARCHAR(1024) NOT NULL,
  expected_tool   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '期望命中的工具，空=只查知识',
  case_type       VARCHAR(16)  NOT NULL DEFAULT 'ANSWER' COMMENT 'ANSWER=规则类 / ORDER=订单类需工具 / REFUSE=知识库没有应拒答',
  last_passed     TINYINT      NOT NULL DEFAULT 0,
  last_score      INT          NOT NULL DEFAULT 0,
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB COMMENT='AI 评测集（自动解决率/幻觉率的分母）';


-- =====================================================================
-- STAGE J · 购物车（W3）
-- =====================================================================

DROP TABLE IF EXISTS cart_item;
CREATE TABLE cart_item (
  id         BIGINT   NOT NULL AUTO_INCREMENT,
  user_id    BIGINT   NOT NULL,
  sku_id     BIGINT   NOT NULL,
  quantity   INT      NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_sku (user_id, sku_id)
) ENGINE=InnoDB COMMENT='购物车';
SET FOREIGN_KEY_CHECKS = 1;
