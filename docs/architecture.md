# Architecture Map

## System Context

```mermaid
flowchart LR
  subgraph actors[外部用户与设备]
    cardholder[持卡人 / 消费操作人员]
    admin[管理 / 财务 / 运维角色]
    infraOps[基础设施运维人员]
    pos[消费终端]
    controller[门禁控制器]
  end

  subgraph providers[外部业务系统]
    paymentChannel[支付渠道：阶段 8 按渠道 profile 接入]
    personSource[人员主数据源：系统待确认]
    noticeProvider[短信 / Push 服务：供应商待确认]
  end

  subgraph management[管理平面：实际网络边界待定]
    opsConsole[Nacos / 数据库 / 消息 / 监控管理面]
  end

  subgraph onecard[一卡通平台]
    gateway[API Gateway]
    transaction[交易服务]
    account[账户服务]
    risk[风控服务]
    paymentAdapter[支付适配服务]
    clearing[清结算服务]
    device[设备接入服务]
    access[门禁服务]
    notification[通知服务]
  end

  cardholder --> gateway
  admin --> gateway
  infraOps --> opsConsole
  gateway --> transaction
  gateway --> account
  gateway --> access
  gateway --> clearing
  transaction --> risk
  transaction --> account
  paymentAdapter <--> paymentChannel
  paymentAdapter --> transaction
  clearing --> account
  transaction --> notification
  paymentAdapter --> notification
  notification --> noticeProvider
  pos <--> device
  device <--> transaction
  controller <--> device
  access --> device
  personSource --> access
```

此图表达目标业务上下文和调用责任，不表示现有 Gateway 路由已安全开放，也不表示支付渠道已经启用。支付回调按阶段 8 的支付宝、微信支付和银联渠道 profile 分别定义，人员主数据来源、通知供应商和设备接入网络仍按各自阶段的契约管理；当前风险/设备 Gateway 路由与安全缺口见 [`阶段0-安全与数据边界初稿.md`](阶段0-安全与数据边界初稿.md)。

`docs/微服务划分.md` defines the eight business boundaries. The root Maven
project aggregates `common`, `gateway`, the service modules, and their public
contracts under `apis/`.

```text
user/admin clients -> gateway -> allowlisted user/admin APIs
payment channels -> channel-specific signed callback ingress -> payment-adapter (phase 8 contract)
terminal controllers -> device-service (authenticated protocol ingress)

transaction -> account-api, risk-api, payment-adapter-api
payment-adapter -> transaction-api (callback contract; HTTP vs durable event TBD)
clearing -> account-api (settlement through the account contract)
access -> device-api (snapshot delivery)
transaction/payment -> notification event (versioned outbox event; notification service consumes at least once)
person directory -> access (master-data contract TBD)
all services -> common
```

The transaction service orchestrates funds changes through service contracts;
only account service owns account balance writes. Terminals use this online
transaction path by default. Terminal-local payment is a bounded failover for
an unexpected connectivity loss, with detection thresholds and the recovery
barrier defined in stage 0 of `docs/开发阶段规划.md`. Access policy snapshots and
device delivery remain separate concerns. Monitoring is composed only from
`deploy/monitoring/`.

The current skeleton POMs include `transaction -> account/risk` and
`access -> device` API dependencies. Phase 8 now records the real-channel
contracts. Payment intent state, callback verification boundary, account top-up
reversal and controlled clearing-file registration have development
implementations. Provider protocols and reconciliation matching remain gated
on selected products and approved test credentials. Gateway now validates OIDC JWTs,
applies a development path/method/role allowlist, strips untrusted identity
headers, and keeps Actuator on a separate management port. The route matrix is
development scaffolding; production exposure, shared rate limits, signed
payment callbacks, and service-to-service identity remain gated. See
`docs/阶段1-Gateway入口白名单.md` and `docs/阶段0-安全与数据边界初稿.md`.
Device protocol ingress has separate authentication and network requirements
from user APIs.

Service modules currently provide runnable Spring Boot and Actuator skeletons.
Domain endpoints, schemas, and external provider integrations are added when
their contracts are defined; this architecture scaffold does not invent them.
The implementation order and per-stage verification gates are documented in
`docs/开发阶段规划.md`.

## Development Stage Status

Stage 3 is complete for the current development server's measured sustainable
rate. The user clarified that 96,000 transactions in 30 minutes is not a hard
acceptance target because the current server cannot sustain that workload. The
1 TPS, 600-request real-transaction run delivered all requests, had zero POST
failures and zero unresolved transactions, and recorded terminal p95/p99 of
30.430/35.813 seconds with accounting reconciliation. A clean 1.5 TPS short
window completed 180 requests with p95/p99 of 47.818/63.177 seconds. The long
1.5 TPS run had POST timeouts after the previous overload and is retained as a
boundary result. The 2 TPS run dropped 10 driver requests and recorded terminal
p95/p99 of 122.883/158.058 seconds, so it is an overload comparison. The
3,000-concurrency 96,000-request overload run sent 72,978, dropped 23,022, and
recorded 89,460 failures. POST p95 was 90.091 seconds and its full terminal p95
did not exist. The transaction service exhausted its 640 MiB heap, and
OceanBase reported `6325 ob clog disk hang`. The tested transaction container
uses a 1 GiB heap, 2 GiB memory limit, and Hikari pool 256. Load-window
statistics show database/storage-path saturation. The VM reports `/dev/sda` as
`QEMU HARDDISK` with `ROTA=1` and `mq-deadline`, but the host's physical media
is unverified. See `tasks/phase3-todo.md` and
`docs/阶段3-联测与容量验证.md`.

Stage 6's Stage 3 performance dependency is satisfied at the measured 1 TPS
development-server rate. Stage 6 still requires terminal/vendor compatibility
evidence, a Stage 6 plan and task list, and hardware-facing acceptance evidence.
The repository has a Stage 5 device-protocol simulator, but no
consumption-terminal implementation or vendor/client compatibility evidence,
and it does not yet have a Stage 6 plan or task list. Hardware-facing acceptance
still needs that evidence, and offline payment remains disabled with a zero
allowance until terminal durability and funds-recovery tests pass.
