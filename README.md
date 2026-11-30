# FreshMart · 社区生鲜预售履约系统

> 个人项目 · Spring Boot 3.5 / MySQL 8 / Redis / Redisson / Spring AI

面向社区家庭的生鲜预售履约系统：用户今晚下单、次日到社区自提点取货。系统覆盖「下单 → 截单集单 → 采购到货 → 缺货分配 → 分拣称重 → 配送自提 → 售后退款 → 对账」全链路，重点解决生鲜预售中**货不够、货不准、货到不了**三类履约不一致，以及由此产生的退款与对账问题。

## 核心能力

- **库存与并发**：Redis Lua 原子预占挡住热点流量，MySQL 预占账本 + 库存流水 + 条件更新兜底；200 并发抢 10 件，10 成功、零超卖。
- **缺货与部分履约**：按支付时间先到先得分配，行级拆行支持部分履约；提供换货 / 次日补发 / 退款三选一，补发落 0 元单复用全链路。
- **退款与对账**：退款状态机 + 渠道幂等键 + 售后额度校验，解决重复退款、退超与卡单；对账区分商品类 / 资金类退款，5 个自提点差额 0。
- **工程化**：9 个定时任务用 Redisson 锁保证多实例不重复执行；Flyway 版本化迁移；接口级角色鉴权；54 个单测 + 端到端冒烟；下单 SQL 18 → 9 条。
- **AI 客服**：Spring AI RAG（30 条知识 + 领域词兜底）、`@Tool` 只读查单且身份取自登录态防越权、32 条评测双校验。

## 技术栈

| 分类 | 选型 |
|---|---|
| 语言 / 框架 | Java 21、Spring Boot 3.5、Spring MVC、Spring Task |
| 数据 | MySQL 8、MyBatis-Plus、Flyway |
| 缓存 / 并发 | Redis、Redisson（分布式锁） |
| AI | Spring AI、通义千问（DashScope OpenAI 兼容模式） |
| 前端 | 原生 JS 单页（用户端 + 运营台，无构建） |
| 测试 | JUnit 5、MockMvc、自研压测器、JMeter |

## 履约链路

```
用户下单/支付
   │  Redis Lua 预占 + MySQL 预占账本/流水
   ▼
23:00 截单 ── 按自提点集单 + 按供应商采购（含损耗率）
   ▼
到货验收 ── 实收 < 需求 → 按支付时间先到先得分配
   ▼                    ├─ 部分满足：拆行（分到的 + 缺的）
缺货处理                 └─ 缺货：换货 / 次日补发（0 元单）/ 退款
   ▼
分拣称重 ── ±5% 不处理、少称按比例退、超重不补、超限转人工
   ▼
配送 ── 派单/发车/到达；异常可改派（仅 PENDING/ASSIGNED/EXCEPTION）
   ▼
自提 ── 6 位码核销；有缺货行落「部分完成」；超时未取自动签收
   ▼
售后/退款 ── 审核 → 自动退款（状态机 + 渠道幂等 + 卡单回收）
   ▼
对账 ── 应收 / 实收 / 应退；差额 =（实收 − 应退）− 应收
```

## 关键设计

### 1. 库存最终一致

- MySQL 是账本（`stock_sku.plan_qty / reserved_qty` + `stock_reserve_log` 流水），Redis 只是 `plan − reserved` 的缓存；
- 下单先 Redis 原子预占、再进事务落库，失败回补 Redis；释放先写唯一流水、再扣账本，**事务提交后**才放 Redis；
- 失败方向永远让 Redis 偏少（宁可少卖、不可超卖）；02:00 对账把缓存漂移按 DB 覆盖，预占差异只报告不自动改。

### 2. 退款状态机

`INIT → PROCESSING → SUCCESS / FAILED`，条件更新抢占执行权；渠道以 `refundNo` 幂等；卡在 `PROCESSING` 超过 2 分钟时**先查渠道**——有流水补账、没流水才退回重试，避免重复退款。

### 3. 对账口径

```
应收 = 应付 − 商品类退款（缺货 / 称重 / 售后 / 替换差价）
应退 = 退款单（INIT / PROCESSING / SUCCESS，FAILED 不算）
差额 =（实收 − 应退）− 应收
```

商品类退款冲减应收，资金类退款（重复支付 / 迟到支付）不冲减；两类混算会导致差额永远不平。

### 4. 缺货三选一

| 方案 | 货从哪来 | 哪天到 | 钱 |
|---|---|---|---|
| 换货 | 当日同类目余量（实收 − 已卖） | 当天 | 退差价 |
| 补发 | 次日重新采购 | 次一履约日 | 不退，落 0 元单 |
| 退款 | — | — | 全额退 |

补发不是退款，是把订单行挪到下一履约日的一张 0 元订单，复用采购/分配/分拣/配送整条链路；取消补发时退款回原单。

## 快速开始

前置：JDK 21、Maven、MySQL 8、Redis。

```bash
# 1. 建库（Flyway 会自动建表并灌种子数据）
mysql -uroot -p -e "CREATE DATABASE fresh_mart DEFAULT CHARACTER SET utf8mb4;"

# 2. 复制本地配置，按需修改数据库/Redis 密码
cp src/main/resources/application-dev.example.yml src/main/resources/application-dev.yml

# 3. 启动
mvn spring-boot:run
```

启动后：

- 用户端：http://localhost:8080/shop.html
- 运营台：http://localhost:8080/index.html
- Swagger：http://localhost:8080/swagger-ui.html

测试账号（种子数据）：

| 账号 | 角色 | 密码 |
|---|---|---|
| 13800000001 | ADMIN（运营台/用户端） | 123456 |
| 13800000002 / 13800000003 | USER | 123456 |

AI 客服为可选能力：配置环境变量 `DASHSCOPE_API_KEY` 后启用；不配置时不影响主链路，客服会提示未配置。

## 压测结果（本机单实例，非生产容量）

| 场景 | 结果 |
|---|---|
| 200 并发抢 10 件 | 10 成功 / 190 售罄 / 0 失败，`reserved=10`、Redis 余量 0 |
| 2000 单 / 50 并发 | 302 req/s、P99 92ms、0 失败 |
| 下单 SQL 优化 | 18 → 9 条/单，P99 500 → 190ms |
| 退款补偿 | 积压 120 笔，50 笔/轮，3 轮清空 |
| 对账 | 5 个自提点差额 0 |

压测工具：`tools/loadtest/OrderLoadTest.java`（单文件、零依赖，按业务码分类统计）。

## 项目结构

```
.
├── pom.xml
├── src/main/java/com/freshmart/
│   ├── common/ config/       统一响应、异常、traceId、安全、Redisson
│   ├── auth/ catalog/ cart/  登录、商品、购物车
│   ├── trade/                下单、幂等、支付、关单、状态机
│   ├── stock/                预占、账本、流水、对账
│   ├── fulfillment/          截单、采购、到货、分配、分拣、配送、自提
│   ├── settlement/           售后、退款、对账
│   ├── ai/                   RAG 客服、工具调用、评测
│   └── domain/ mapper/       实体与 Mapper
├── src/main/resources/
│   ├── application.yml
│   ├── application-dev.example.yml
│   └── db/migration/         Flyway V1–V18
├── db/schema.sql             最终表结构
├── docs/                     业务规则、领域模型、接口、性能复盘等
└── tools/loadtest/           自研压测器
```

## 文档

- [业务规则](docs/01-业务规则.md)
- [领域模型与表结构](docs/02-领域模型与表结构.md)
- [接口清单](docs/03-接口清单.md)
- [技术选型](docs/04-技术选型.md)
- [表清单](docs/05-表清单.md)
- [支付链路](docs/06-支付链路.md)
- [运营台操作手册](docs/07-运营台操作手册.md)
- [演示脚本](docs/08-演示脚本.md)
- [性能优化与故障复盘](docs/10-性能优化与故障复盘.md)

## 说明与边界

- 单机、单体应用；没有引入 MQ，最终一致用「本地消息表 + 定时补偿」；
- 支付为 Mock 渠道，便于演示完整回调与退款链路；
- 压测为本机单实例结果，不代表生产容量；
- `docker-compose.yml` 未在本机验证，仅作部署参考；
- 项目用于学习与面试交流。
