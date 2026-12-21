# 阶段 6 消费终端本机模拟器

消费状态机和演示程序运行在开发电脑，不连接 POS 硬件或真实交易服务。`phase6-consumption-demo.mjs` 使用本机演示 adapter，事件提交返回 ACCEPTED 后模拟交易业务状态。另提供 `phase6-device-http-transport.mjs`，使用 PEM 设备证书、私钥和服务端 CA 建立 mTLS，并按设备协议签名在线扣款、离线事件、策略查询和交易状态查询。Node 单测验证 JWS 和消息身份，环境门控的 Java TLS 集成测试还会启动 Node adapter 访问真实的本机设备服务，覆盖超时转离线 outbox 和终态状态查询。

在 PowerShell 中设置演示策略和运行参数：

~~~powershell
$env:PHASE6_RESPONSE_TIMEOUT_MS = "25"
$env:PHASE6_BATCH_SIZE = "2"
$env:PHASE6_MAX_OFFLINE_TRANSACTIONS = "100"
$env:PHASE6_RECOVERY_POLL_INTERVAL_MS = "50"
$env:PHASE6_DEMO_COUNT = "5"
$env:PHASE6_LEDGER_PATH = Join-Path $env:TEMP "onecard-phase6-terminal.wal"
$env:PHASE6_POLICY_JSON = '{"version":1,"expiresAt":"2030-01-01T00:00:00Z","poolLimitMinor":"100000","remainingMinor":"100000","maxTransactionMinor":"5000","offlineAuthorization":{"reservationId":"44444444-4444-4444-8444-444444444444","tokenVersion":1},"freezeEntries":[]}'
node terminals/onecard-terminal-common/tools/phase6-consumption-demo.mjs
node --test terminals/onecard-terminal-common/test/phase6-consumption-simulator.test.mjs

# 开发电脑负载与恢复指标
$env:PHASE6_LOAD_TERMINALS = "4"
$env:PHASE6_LOAD_TRANSACTIONS = "20"
node terminals/onecard-terminal-common/tools/phase6-consumption-load.mjs
~~~

响应截止时间、批大小、待处理队列上限和后台恢复轮询间隔必须显式设置。PHASE6_POLICY_JSON 是模拟的服务端策略输入，金额单位为分，包含服务端预留身份和 tokenVersion，冻结名单 mode 支持 0 至 4。离线预留来自策略，不从单笔消费输入覆盖。默认演示数据是合成数据。不要使用真实卡号、账户信息或生产额度策略。

演示输出只包含交易数、状态和额度汇总，不输出账户或卡片标识。WAL 是本机明文开发测试文件，须使用隔离合成数据并自行清理；不要把它配置在仓库目录下。

演示 adapter 会让在线扣款超时、接受消费事件并立即返回 COMPLETED，因此不验证 HTTP/mTLS/JWS、服务端 outbox/RocketMQ、交易服务或账户账本。HTTPS adapter 需要目标设备服务已启用设备协议和对应 ACTIVE 设备证书。有效账户预留策略用于超时后的离线故障切换和本机“模拟离线消费”操作，须在终端联网时预载。模拟离线消费只将交易持久化到终端 WAL 并扣减本地预留副本，不会发在线扣款请求；点击联网补传后，仍需读取平台交易终态才显示平台账务结果。没有有效预留时不能离线受理。

阶段 6 的 Java 集成验收从本机 Node mTLS/JWS adapter 发起设备 HTTPS 请求，等待可控的在线响应超时，核对设备 outbox 身份，再从本机 RocketMQ 5.3.1 查询 broker 中的同一消息并通过交易服务正式消费监听器处理。交易服务使用真实 inbox、在线扣款状态机和离线预留对账逻辑，账户 facade 由测试连接到真实 `AccountDomainService` 和隔离 H2 账本。用例逐笔核对 journal、预留余额、book/available/reserved balance 和账户账本平衡。设备到交易的在线 Feign 响应和设备策略预留读取由集成测试中的桥接替身提供，风险结果使用确定性测试决策。容量子测试经正式 outbox relay 和消费 listener 运行 60 秒 50 笔/秒持续输入及 6,000 笔 outbox 突发，突发到达约 661 笔/秒，3,000 笔在突发阶段发布至 broker，最大未完成积压 3,031 笔，最后一笔注入后 72.462 秒清空，最终逐笔核对 9,000 笔交易和账户账本。该数据是开发电脑单机 RocketMQ/H2 基线，不测独立服务进程间 OAuth、生产风险链路、OceanBase 容量或 POS 硬件。

在 Windows 开发电脑启动隔离 RocketMQ 并运行这条联合验收：

~~~powershell
.\scripts\phase6-e2e-local.ps1
~~~

HTTPS adapter 的组合入口会先请求设备端离线策略，再用返回的策略启动本地账本。开发代码可按以下方式构建终端对象：

~~~js
import { createPhase6DeviceTerminal } from './phase6-device-http-transport.mjs';

const accountId = process.env.ONECARD_ACCOUNT_ID;
const cardId = process.env.ONECARD_CARD_ID;
const terminal = await createPhase6DeviceTerminal({
  storagePath: process.env.PHASE6_LEDGER_PATH,
  baseUrl: process.env.ONECARD_DEVICE_BASE_URL,
  tenantId: process.env.ONECARD_TENANT_ID,
  terminalId: process.env.ONECARD_TERMINAL_ID,
  cardId,
  certificatePath: process.env.ONECARD_DEVICE_CERTIFICATE,
  privateKeyPath: process.env.ONECARD_DEVICE_PRIVATE_KEY,
  certificateAuthorityPath: process.env.ONECARD_SERVER_CA,
  requestTimeoutMs: Number(process.env.PHASE6_HTTP_TIMEOUT_MS),
  responseTimeoutMs: Number(process.env.PHASE6_RESPONSE_TIMEOUT_MS),
  batchSize: Number(process.env.PHASE6_BATCH_SIZE),
  maxOfflineTransactions: Number(process.env.PHASE6_MAX_OFFLINE_TRANSACTIONS)
});

try {
  await terminal.charge({
    accountId,
    cardId,
    amount: '1.00',
    currency: 'CNY',
    occurredAt: new Date().toISOString()
  });
  await terminal.resumeUntilDrained({
    pollIntervalMs: Number(process.env.PHASE6_RECOVERY_POLL_INTERVAL_MS)
  });
} finally {
  await terminal.close();
}
~~~

上述代码只说明 Node 开发 adapter 的调用方式。证书发行、设备协议开关、服务端 OAuth 调用方和账户预留由隔离测试环境提供。不得将测试私钥、合成 WAL 或演示策略用于生产。

负载脚本只量化开发电脑上的终端状态机和本地恢复过程，输出终端数、每终端交易数、在线尝试数、离线受理数、批次清空时间及扣款请求 p50/p95/p99。该结果不代表交易服务、数据库或 RocketMQ 的可持续吞吐。
