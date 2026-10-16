# 智能体收款单支付场景 — 支付宝 MCP Server 解决方案

| 属性 | 内容 |
|------|------|
| 方案名称 | 智能体收款单支付场景 — 支付宝 MCP Server |
| 版本 | V1.0 |
| 日期 | 2026-10-14 |
| 关联文档 | 《支付服务中台 需求规格说明书》（`docs/需求规格说明书.md`） |
| 状态 | 待评审 |

---

## 1. 方案概述

构建一个 **MCP Server（Model Context Protocol Server）**，将支付宝的收款能力（**当面付扫码下单、手机网站支付 WAP、订单查询、关单、退款**）封装为一组标准的 **MCP 工具（Tools）**。AI 智能体（Claude、各类 Agent 框架）通过 MCP 协议调用这些工具，即可在对话或自动化流程中完成：

> **创建收款单 → 返回二维码/支付链接 → 用户用支付宝支付 → 智能体查询到账 → 确认完成**

一句话价值：**让智能体具备「收钱」能力，且无需理解支付宝的签名、加解密、回调等复杂细节。**

---

## 2. 背景与目标

### 2.1 背景

- 智能体应用（客服、财务、催收、SaaS 内的 AI 助手）越来越需要**直接在对话流中生成收款单、跟踪到账状态**。
- 支付宝开放接口复杂（签名、证书/密钥、异步回调、状态机），智能体直接对接成本高、易出错。
- MCP 已成为智能体接入外部能力的标准协议，用 MCP Server 封装支付是自然选择。

### 2.2 目标

| 目标 | 说明 |
|------|------|
| 标准化 | 用 MCP Tool 暴露「创建/查询/关闭/退款」四个核心动作，屏蔽支付宝差异 |
| 安全 | 密钥集中管理、金额上限、调用审计，智能体侧零密钥 |
| 幂等可靠 | 收款单幂等、状态机正确、可主动查询（智能体无回调能力，以轮询为主） |
| 可落地 | 复用现有技术栈（Java 24 + Spring Boot + alipay-sdk-java + ZXing） |

### 2.3 范围

**本期（MVP）**：支付宝当面付扫码收款（`precreate`）、手机网站支付 WAP（跳转链接）、订单查询、主动关单、退款。
**可选（P1）**：二维码图片生成（ZXing 转 base64 PNG）。
**范围外**：微信支付、对账、分佣结算。

---

## 3. 业务场景

本方案覆盖两类业务场景，**共用同一套 MCP 工具**，仅通过 `createCollectionOrder` 的 `scene` 参数区分支付形态。

### 3.1 场景 A：门店/商户「智能收款码」（线下当面收）

**谁在收**：商户店员，或商户 App（`payment-merchant`）里的 AI 收银助手。
**做什么**：输入金额 + 事由 → 生成支付宝收款码 → 顾客扫码付款 → 实时查到账。

| 步骤 | 动作 |
|------|------|
| 1 | 店员/智能体报出金额与事由，如「收 88 元，奶茶」 |
| 2 | 智能体调用 `createCollectionOrder(amount=8800, subject="奶茶", scene="precreate")` |
| 3 | MCP Server 调 `alipay.trade.precreate`，返回二维码串 `qr_code` |
| 4 | 智能体用 `generateQrCode` 渲染二维码图片，展示给顾客 |
| 5 | 顾客支付宝扫码付款 |
| 6 | 智能体轮询 `queryCollectionOrder` 至 `TRADE_SUCCESS`，播报「已到账 88 元」 |

**特点**：支付宝**当面付**（`precreate`）为主；高频、金额小、要求秒级到账确认；收款形态固定为「扫码」。

### 3.2 场景 B：AI 客服/催收「对话中收款」（线上）

**谁在收**：企业 AI 客服、AI 催收/续费助手。
**做什么**：在对话流里，因欠费、续费、补差价、违约金等原因，当场生成收款单，发二维码或跳转链接给客户。

| 步骤 | 动作 |
|------|------|
| 1 | 客户问「我这个月服务费多少？」智能体答「199 元」 |
| 2 | 智能体调用 `createCollectionOrder(amount=19900, subject="XX会员续费", scene="wap")` |
| 3 | MCP Server 调 `alipay.trade.wap.pay`，返回跳转链接 `payUrl` |
| 4 | 智能体把链接（或二维码）发给客户 |
| 5 | 客户点击链接/扫码，在支付宝完成付款 |
| 6 | 智能体轮询 `queryCollectionOrder` 至 `TRADE_SUCCESS`，告知「已到账，服务已开通」 |

**特点**：收款金额由对话临时产生；收款对象是散客；**扫码（`precreate`）与跳转链接（`wap`）两种形态都要支持**，由对话上下文决定用哪种。

### 3.3 场景选择

| 维度 | 场景 A（当面付） | 场景 B（WAP/扫码） |
|------|----------------|-------------------|
| 付款人在场方式 | 面对面，扫码 | 线上，点链接或扫码 |
| 支付宝接口 | `alipay.trade.precreate` | `alipay.trade.wap.pay` / `precreate` |
| `scene` 取值 | `precreate` | `wap` 或 `precreate` |
| 到账确认 | 轮询（秒级） | 轮询（秒级）+ 异步通知兜底 |

### 3.4 角色

| 角色 | 说明 |
|------|------|
| AI 智能体 / MCP Client | 发起工具调用的宿主（客服助手、收银助手、Claude Desktop、Agent 框架） |
| MCP Server | 本方案构建的支付能力服务 |
| 支付宝开放平台 | 实际收款渠道 |
| 付款用户 | 线下顾客（场景 A）/ 线上客户（场景 B） |

---

## 4. 总体架构

```text
┌─────────────────────────────────────────────────────────────┐
│  AI 智能体（MCP Client / Host）                              │
│  - 对话中发起收款、查询到账                                     │
└───────────────────────────────┬─────────────────────────────┘
                                │ MCP 协议（JSON-RPC）
                                │ 传输：Streamable HTTP / STDIO
┌───────────────────────────────▼─────────────────────────────┐
│                     支付宝 MCP Server（Java）                  │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐          │
│  │ 工具层 Tools │  │ 支付宝适配器 │  │ 状态/幂等存储 │          │
│  │ create/query│  │ AlipayClient│  │ MySQL/Redis  │          │
│  │ close/refund│  │ 签名/验签    │  │   （可选）    │          │
│  └──────┬──────┘  └──────┬──────┘  └─────────────┘          │
│         │                │                                    │
│         │       alipay-sdk-java（RSA2 证书/密钥签名）          │
└─────────┼────────────────┼───────────────────────────────────┘
          │                ▼
          │      ┌──────────────────────┐
          └──────│  支付宝开放平台       │
                 │  precreate/query/    │
                 │  cancel/refund/notify│
                 └──────────┬───────────┘
                            ▼
                     付款用户（支付宝 App）
```

### 4.1 部署形态（两种，推荐先 A 后 B）

| 方案 | 说明 | 适用 |
|------|------|------|
| **A. 直连支付宝 SDK** | MCP Server 直接封装 alipay-sdk-java | MVP 快速落地、独立部署 |
| **B. 复用支付中台** | MCP Server 作为薄网关，调用《支付中台》的统一下单/查询接口 | 中台已建成、需统一对账/风控 |

> 推荐：MVP 阶段用 A 直连；中台能力（对账、风控、统一商户）成熟后切换为 B，MCP 工具契约保持不变。

---

## 5. MCP 工具设计（核心）

### 5.1 工具清单

| 工具名 | 支付宝接口 | 用途 | 优先级 |
|--------|-----------|------|--------|
| `createCollectionOrder` | `alipay.trade.precreate` / `alipay.trade.wap.pay` | 创建收款单，按 `scene` 返回二维码串或跳转链接 | P0 |
| `queryCollectionOrder` | `alipay.trade.query` | 查询收款单支付状态 | P0 |
| `closeCollectionOrder` | `alipay.trade.cancel` | 关闭未支付收款单 | P0 |
| `refundOrder` | `alipay.trade.refund` | 退款（全额/部分） | P0 |
| `generateQrCode` | —（本地 ZXing） | 将二维码串渲染为图片 | P1 |

> 设计原则：工具**无状态、快速返回**；智能体侧负责轮询节奏，MCP Server 不做长阻塞等待。

### 5.2 工具定义（JSON Schema）

#### 5.2.1 `createCollectionOrder` 创建收款单

```json
{
  "name": "createCollectionOrder",
  "description": "创建一笔支付宝收款单。scene=precreate（默认）返回二维码串供用户扫码支付；scene=wap 返回手机网站跳转链接。金额单位为分。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "amount":       { "type": "integer", "description": "收款金额，单位：分（如 19900 表示 199.00 元）" },
      "subject":      { "type": "string",  "description": "收款事由/商品标题，展示在支付宝付款页" },
      "outTradeNo":   { "type": "string",  "description": "商户订单号，可选；不传则服务端自动生成" },
      "expireMinutes":{ "type": "integer", "description": "收款单有效期（分钟），默认 15，超过自动关单" },
      "scene":        { "type": "string",  "enum": ["precreate", "wap"], "default": "precreate", "description": "支付场景：precreate=扫码，wap=手机网站跳转" },
      "notifyUrl":    { "type": "string",  "description": "可选：支付结果异步通知地址" }
    },
    "required": ["amount", "subject"]
  },
  "outputSchema": {
    "type": "object",
    "properties": {
      "orderId":     { "type": "string" },
      "outTradeNo":  { "type": "string" },
      "qrCode":      { "type": "string", "description": "当面付二维码串（scene=precreate 时返回）" },
      "payUrl":      { "type": "string", "description": "手机网站支付链接（scene=wap 时返回）" },
      "status":      { "type": "string" },
      "expireTime":  { "type": "string" }
    }
  }
}
```

#### 5.2.2 `queryCollectionOrder` 查询收款单

```json
{
  "name": "queryCollectionOrder",
  "description": "查询收款单支付状态。返回 WAIT_BUYER_PAY（待支付）/ TRADE_SUCCESS（成功）/ TRADE_CLOSED（已关闭）/ TRADE_FINISHED（交易完成）等。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "outTradeNo": { "type": "string", "description": "商户订单号（与 orderId 二选一）" },
      "orderId":    { "type": "string", "description": "中台收款单号（与 outTradeNo 二选一）" }
    }
  },
  "outputSchema": {
    "type": "object",
    "properties": {
      "outTradeNo":   { "type": "string" },
      "status":       { "type": "string" },
      "amount":       { "type": "integer" },
      "paidAmount":   { "type": "integer", "description": "实付金额（分）" },
      "buyerId":      { "type": "string",  "description": "付款人支付宝用户号（脱敏处理）" },
      "gmtPayment":   { "type": "string",  "description": "支付时间" },
      "tradeNo":      { "type": "string",  "description": "支付宝交易号" }
    }
  }
}
```

#### 5.2.3 `closeCollectionOrder` 关闭收款单

```json
{
  "name": "closeCollectionOrder",
  "description": "关闭一笔未支付的收款单。已支付订单不可关闭。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "outTradeNo": { "type": "string" },
      "orderId":    { "type": "string" }
    }
  }
}
```

#### 5.2.4 `refundOrder` 退款

```json
{
  "name": "refundOrder",
  "description": "对已支付收款单发起退款。金额单位为分，可全额或部分退款。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "outTradeNo":   { "type": "string" },
      "orderId":      { "type": "string" },
      "refundAmount": { "type": "integer", "description": "退款金额（分）；不传则全额退款" },
      "reason":       { "type": "string" }
    }
  }
}
```

---

## 6. 支付宝接口对接

### 6.1 使用的支付宝接口

| 接口 | 说明 | 关键返回 |
|------|------|---------|
| `alipay.trade.precreate` | 当面付预下单，生成二维码 | `qr_code` |
| `alipay.trade.query` | 交易查询 | `trade_status`、`buyer_user_id`、`gmt_payment`、`trade_no` |
| `alipay.trade.cancel` | 交易关闭（未支付） | `action`、`retry_flag` |
| `alipay.trade.refund` | 退款 | `fund_change`、`refund_fee` |
| `alipay.trade.wap.pay` | 手机网站支付（场景 B） | 返回跳转 URL |
| 异步通知 | 支付结果通知 | 需验签 |

### 6.2 交易状态映射

| 支付宝 `trade_status` | 中台/工具状态 | 含义 |
|----------------------|--------------|------|
| `WAIT_BUYER_PAY` | `WAIT_BUYER_PAY` | 待支付 |
| `TRADE_SUCCESS` | `TRADE_SUCCESS` | 支付成功（可退款） |
| `TRADE_FINISHED` | `TRADE_FINISHED` | 交易完成（不可退款） |
| `TRADE_CLOSED` | `TRADE_CLOSED` | 交易关闭 |

### 6.3 签名与配置

- **签名方式**：RSA2（`signType=RSA2`），支持**证书模式**与**公钥模式**（与既有 `alipay-sdk-java` 一致）。
- **关键配置**（`application.yml`，全部服务端保存，智能体不可见）：

```yaml
alipay:
  gateway: https://openapi.alipay.com/gateway.do
  app-id: ${ALIPAY_APP_ID}
  private-key: ${ALIPAY_PRIVATE_KEY}          # 应用私钥（或应用私钥证书）
  alipay-public-key: ${ALIPAY_PUBLIC_KEY}     # 支付宝公钥（或支付宝公钥证书）
  sign-type: RSA2
  format: json
  charset: utf-8
```

### 6.4 关键代码骨架（支付宝适配器）

```java
@Service
public class AlipayPaymentService {

    private final AlipayClient client;

    /** 创建收款单（当面付预下单） */
    public PrecreateResult precreate(int amountInCents, String subject,
                                     String outTradeNo, int expireMinutes) {
        AlipayTradePrecreateRequest req = new AlipayTradePrecreateRequest();
        req.setNotifyUrl(notifyUrl);

        AlipayTradePrecreateModel model = new AlipayTradePrecreateModel();
        model.setOutTradeNo(outTradeNo);
        model.setTotalAmount(AlipayAmount.ofCents(amountInCents).toYuan()); // 分 → 元
        model.setSubject(subject);
        model.setTimeoutExpress(expireMinutes + "m");
        req.setBizModel(model);

        AlipayTradePrecreateResponse resp = client.execute(req);
        if (!resp.isSuccess()) {
            throw new PaymentException(resp.getCode(), resp.getMsg());
        }
        return new PrecreateResult(resp.getQrCode(), resp.getOutTradeNo());
    }

    /** 创建收款单（手机网站支付，返回跳转表单/URL） */
    public String wapPay(int amountInCents, String subject,
                         String outTradeNo, String returnUrl) {
        AlipayTradeWapPayRequest req = new AlipayTradeWapPayRequest();
        AlipayTradeWapPayModel model = new AlipayTradeWapPayModel();
        model.setOutTradeNo(outTradeNo);
        model.setTotalAmount(AlipayAmount.ofCents(amountInCents).toYuan());
        model.setSubject(subject);
        model.setProductCode("QUICK_WAP_WAY");      // WAP 固定产品码
        req.setBizModel(model);
        req.setReturnUrl(returnUrl);                 // 支付完成回跳地址

        AlipayTradeWapPayResponse resp = client.pageExecute(req);
        return resp.getBody();                       // 返回自动提交表单/跳转链接
    }

    /** 查询收款单 */
    public QueryResult query(String outTradeNo) {
        AlipayTradeQueryRequest req = new AlipayTradeQueryRequest();
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        model.setOutTradeNo(outTradeNo);
        req.setBizModel(model);

        AlipayTradeQueryResponse resp = client.execute(req);
        if (!resp.isSuccess()) {
            throw new PaymentException(resp.getCode(), resp.getMsg());
        }
        return QueryResult.from(resp);
    }
}
```

---

## 7. 核心时序

### 7.1 创建收款单 + 轮询到账

```text
智能体            MCP Server              支付宝                用户
  │ createCollectionOrder │                    │                  │
  │──────────────────────>│ alipay.trade.precreate │               │
  │                       │──────────────────────>│                 │
  │                       │<────── qr_code ────────│                 │
  │<──── qrCode/orderId ──│                       │                 │
  │   （呈现二维码给用户）   │                       │                 │
  │                       │                       │<── 扫码支付 ────│
  │ queryCollectionOrder  │                       │                 │
  │──────────────────────>│ alipay.trade.query     │                 │
  │                       │──────────────────────>│                 │
  │<── WAIT_BUYER_PAY ────│<── WAIT_BUYER_PAY ─────│                 │
  │   （轮询，间隔 2~3s）    │                       │                 │
  │ queryCollectionOrder  │ alipay.trade.query     │                 │
  │──────────────────────>│──────────────────────>│                 │
  │<── TRADE_SUCCESS ─────│<── TRADE_SUCCESS ──────│                 │
  │   「已到账」            │                       │                 │
```

### 7.2 异步通知（可选，用于状态兜底）

```text
支付宝 ──notify(验签)──> MCP Server ──更新本地订单状态（幂等）──> [可选] 转发智能体回调地址
```

> 智能体通常**没有稳定回调地址**，因此以「查询轮询」为主；异步通知仅用于 MCP Server 侧本地状态的准实时更新，两者通过状态机保持一致。

---

## 8. 关键设计

### 8.1 幂等与状态机

- **幂等键**：`outTradeNo`（商户订单号）唯一。同一 `outTradeNo` 的 `createCollectionOrder` 重复调用返回同一笔收款单，不重复下单。
- **状态机**：`CREATED → WAIT_BUYER_PAY → TRADE_SUCCESS / TRADE_CLOSED`；`TRADE_SUCCESS → REFUNDED`。
- **并发安全**：状态变更用 Redis 分布式锁（Redisson）保护，防止「查询/关闭/退款」并发竞态。

### 8.2 轮询 vs 回调

| 方式 | 说明 | 结论 |
|------|------|------|
| 智能体轮询 | 智能体按需/定时调 `queryCollectionOrder` | **主方案**（智能体无回调能力） |
| 异步通知 | 支付宝 → MCP Server → 更新本地状态 | 兜底，加速状态准确 |

建议 MCP Server 在返回结果中附带 `status`，并约定智能体轮询间隔（如 2~3 秒），最多轮询到 `expireMinutes` 到期。

### 8.3 安全（关键）

| 项 | 措施 |
|----|------|
| 密钥隔离 | 支付宝私钥/证书仅存于 MCP Server 服务端，**绝不作为工具参数暴露** |
| 接入鉴权 | MCP Server 对 Client 鉴权（API Key / OAuth），Streamable HTTP 传输加密 |
| 金额上限 | 单笔金额上限可配，超限拒绝并告警 |
| 审计 | 每次工具调用记录：调用方、金额、事由、订单号、时间（不可篡改日志） |
| 大额确认 | 超过阈值（如 1000 元）的创建/退款，要求 Host 层人工确认 |
| 脱敏 | `buyerId` 等个人信息在工具返回中脱敏 |

### 8.4 金额处理

- 工具入参/出参统一用**分（整数）**，避免浮点误差（对齐《需求规格说明书》NFR-7.1.5）。
- 内部转支付宝的「元」字符串时用 `BigDecimal` 转换，禁止 `double`。

---

## 9. 技术实现

### 9.1 依赖（`pom.xml` 增量）

```xml
<properties>
  <mcp.version>0.10.0</mcp.version>          <!-- 以官方最新稳定版为准 -->
</properties>

<dependencies>
  <!-- Spring Boot Web -->
  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
  </dependency>

  <!-- MCP Java SDK -->
  <dependency>
    <groupId>io.modelcontextprotocol.sdk</groupId>
    <artifactId>mcp</artifactId>
    <version>${mcp.version}</version>
  </dependency>

  <!-- 支付宝 SDK -->
  <dependency>
    <groupId>com.alipay.sdk</groupId>
    <artifactId>alipay-sdk-java</artifactId>
    <version>4.40.831.ALL</version>
  </dependency>

  <!-- 二维码（可选） -->
  <dependency>
    <groupId>com.google.zxing</groupId>
    <artifactId>core</artifactId>
    <version>3.5.3</version>
  </dependency>

  <!-- Redisson（状态并发保护，可选） -->
  <dependency>
    <groupId>org.redisson</groupId>
    <artifactId>redisson-spring-boot-starter</artifactId>
    <version>3.27.2</version>
  </dependency>
</dependencies>
```

> 也可用 Spring AI 的 MCP Server starter（`spring-ai-starter-mcp-server-webmvc` + `@Tool` 注解）减少样板代码，版本以 Spring AI 与 Spring Boot 3.4.x 的兼容矩阵为准。

### 9.2 传输方式

| 方式 | 适用 | 说明 |
|------|------|------|
| **Streamable HTTP** | 远程共享服务（推荐） | 多智能体/多业务方通过 URL 接入，需鉴权 |
| **STDIO** | 本地单机 | 由 Claude Desktop / 本地 Agent 进程拉起，无网络暴露 |

### 9.3 目录结构

```text
ai-mcp/
├── docs/
│   ├── 需求规格说明书.md
│   └── 智能体收款单-支付宝MCP-Server解决方案.md
└── src/main/java/org/example/
    ├── mcp/
    │   ├── McpServerConfig.java          # 注册工具、启动传输
    │   └── tool/
    │       ├── CreateOrderTool.java
    │       ├── QueryOrderTool.java
    │       ├── CloseOrderTool.java
    │       └── RefundOrderTool.java
    ├── alipay/
    │   ├── AlipayConfig.java             # AlipayClient Bean
    │   └── AlipayPaymentService.java     # precreate/query/cancel/refund
    ├── order/
    │   ├── PaymentOrder.java             # 订单实体 + 状态机
    │   └── PaymentOrderMapper.java       # MyBatis-Plus
    └── security/
        └── ToolAuthInterceptor.java      # 调用鉴权 + 审计
```

### 9.4 工具注册骨架（MCP Java SDK）

```java
@Configuration
public class McpServerConfig {

    @Bean
    McpServer mcpServer(AlipayPaymentService alipayService,
                        ToolAuthInterceptor auth) {
        McpServer server = McpServer.sync(StdioServerTransport.class);

        // 创建收款单
        server.addTool(
            new McpServerFeatures.SyncToolRegistration(
                new Tool("createCollectionOrder", "...", schema),
                (req) -> auth.check(req).andThen(alipayService::createCollectionOrder)
            )
        );
        // ... queryCollectionOrder / closeCollectionOrder / refundOrder 同理

        return server;
    }
}
```

---

## 10. 安全与权限（汇总）

1. **密钥不出服务端**：支付宝私钥、证书只在 `alipay` 配置层，工具接口不接收任何密钥类参数。
2. **Client 鉴权**：Streamable HTTP 模式下强制 API Key / OAuth2 鉴权，防止任意方发起收款/退款。
3. **最小权限**：不同智能体可授予不同工具子集（如只读查询、不可退款）。
4. **额度与风控**：单笔上限、日累计上限、异常频率告警。
5. **全量审计**：每次工具调用落库，包含来源、金额、事由、结果，便于追溯与对账。

---

## 11. 部署

| 项 | 说明 |
|----|------|
| 运行环境 | JDK 24，Spring Boot 3.4.5 |
| 传输 | Streamable HTTP（生产，推荐） / STDIO（本地） |
| 依赖服务 | MySQL（订单落库）、Redis（分布式锁/缓存，可选） |
| 配置 | 支付宝 appId/私钥/公钥通过环境变量或密钥中心注入，不落明文仓库 |
| 监控 | 工具调用 QPS、失败率、订单状态分布、到账延迟告警 |

---

## 12. 与支付中台的关系

- **MVP**：MCP Server 直连支付宝 SDK（方案 A），快速交付收款场景。
- **演进**：支付中台建成后，MCP Server 改为调用中台的「统一下单 / 查询 / 退款」接口（方案 B），获得统一对账、风控、多商户管理能力。
- **契约稳定**：MCP 工具名与输入输出 schema 保持不变，上层智能体无感知。

---

## 13. 风险与待确认

| 编号 | 风险/待确认 | 建议 |
|------|-----------|------|
| R-1 | 智能体无稳定回调，纯轮询存在延迟与查询频率上限 | 以轮询为主 + 异步通知兜底；约定轮询间隔与最大时长 |
| R-2 | 退款需谨慎，误退风险 | 退款工具设独立授权 + 大额人工确认 + 金额校验 |
| R-3 | MCP Java SDK 版本与 Spring Boot 3.4.5 / JDK 24 兼容性 | 落地前验证官方最新稳定版兼容矩阵 |
| R-4 | 支付宝商户号/证书是否就绪 | 需运营侧提供测试与生产两套凭证 |
| R-5 | 多智能体并发调用同一商户下的收款 | 以 `outTradeNo` 幂等 + 分布式锁兜底 |

---

## 14. 交付建议

| 阶段 | 内容 |
|------|------|
| P0（MVP） | `createCollectionOrder`（当面付扫码 + WAP）/ `queryCollectionOrder` + 鉴权审计 |
| P1 | `closeCollectionOrder` / `refundOrder` + 二维码图片生成 |
| P2 | 接入支付中台、异步通知兜底、对账、多商户/多渠道 |

---
