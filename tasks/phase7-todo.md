# 阶段 7 任务清单

**状态**  阶段 7 开发任务、自动化验收及退出评审通过。开发环境按目标服务边界与协议运行，使用持久化、文件锁保护的开发 Ed25519 key store、合成人员/资产、开发 CA 和门禁控制器模拟器。已实现 HR 批量接入、三类快照独立签发与同命令下发、opaque credentialRef、撤权闭环、S3 Object Lock 审计归档和租户级签名 key 轮换。轮换包含控制器准备、升级、旧快照有效期等待、旧 key 撤权及 CANCEL 回滚 ACK。8,000 合成人员/100 范围基准运行 3 轮；8,000 权限到 100 高安全控制器 ACK 为 1,403 ms，20 次策略发布合并为一条范围刷新请求。OceanBase V1–V18 与本地 S3 兼容对象锁集成验证通过。全仓 clean verify、OpenAPI lint/compatibility 和工作区检查均已执行。

本清单与 [实施计划](phase7-plan.md) 一一对应。每项只有在代码/文档、测试和对应证据完整后才能勾选。阶段 7 开发验收使用开发 CA 与模拟控制器测试，生产配置通过证书/信任根替换复用相同协议实现。

## 本轮软件进展

- [x] Access 服务加入 DoorAsset、DoorPolicy 草稿、版本分配、按租户/门型/安全分区发布校验和撤销流程。缺少逐门实际参数、未批准策略、能力缺失或撤权/离线互锁不满足时拒绝发布。
- [x] Access V4/V5/V6 迁移支持策略草稿、版本记录、策略审计链/事务内投递、独立门禁事件分类审计及凭证快照；V7 增加逐门控制器型号/固件/协议/容量/缓存 TTL。V13 增加 KEY_ROTATION 分类审计，V14 增加独立消费额度快照存储，V15 增加 HR 事件 inbox 和逐人修订游标。OceanBase 最新验收脚本使用临时应用账号，远端连接超时后改试本地隔离实例。
- [x] Device 服务 V17 保存控制器能力声明，增加受独立 assessor scope 与 caller allowlist 保护的声明写入接口，以及只读内部查询接口。阶段 7 以测试 CA/模拟控制器生成声明与协议输入。
- [x] Device V18 为 Master–Slave 组固件版本更新提供事务锁；同组已登记控制器的已知固件版本不一致时拒绝新的 `verified` 声明。
- [x] Access 发布通过按租户选择的 Device 服务 client registration 查询能力；租户未映射、Device 服务失败或设备无能力记录时拒绝发布。
- [x] 策略验证覆盖逐门消防批准证据、失电/UPS/消防优先关系、OSDP Secure Channel AES-128、不降级、链路保护、固件/白名单、Master–Slave 固件一致性、控制器容量、离线事件容量、缓存 TTL/撤权 SLA/最长断网窗口，以及消费额度批准证据。
- [x] Access 门策略与 Device 能力相关实现定向测试通过。逐门资产新增字段、H2 V7 迁移、管理 API 读写和资产/设备能力一致性测试通过。
- [x] DoorAsset V7、快照交付/审计 V8–V9、凭证使用审计字段 V10、权限变更刷新队列 V11、留存策略 V12、KEY_ROTATION 分类 V13、消费额度快照 V14、HR inbox V15、opaque credentialRef V16、对象归档元数据 V17、租户级 key rotation workflow V18 已加入 Flyway。OceanBase CE 4.4.2 本地隔离 schema 已迁移 V1–V18。
- [x] Access 权限快照出站使用同租户/门幂等键、精确批准 DoorAsset/最新已发布 DoorPolicy、策略 TTL、稳定开发 Ed25519 key store、transactional outbox、Device 命令重试/轮询及 ACK 版本/摘要匹配。API 默认关闭并受独立 snapshot scope、caller allowlist、tenant claim 保护。
- [x] 已应用人员授权修订写入范围刷新队列，后台按批准门清单签发完整新权限快照并提交 Device outbox。离职撤权集成测试确认设备快照中不再包含被撤权人员，REVOCATION 审计仍可独立查询。
- [x] 模拟器验证五类门消防/断电矩阵、按门型策略无全局默认、签名/摘要/版本/过期拒绝、权限与凭证快照命令原子载入、单次凭证并发原子消费与重启后 usedAt 恢复、恢复顺序和事件补传重试。
- [x] 临时凭证成功通行事件包含 `credentialRef` 与 `usedAt`，ACCESS inbox 字段白名单和 V10 审计表将其独立保存。OceanBase 脚本对 inbox、门禁审计、策略审计、快照交付审计和留存策略同时撤销应用账号 UPDATE/DELETE，并由数据库触发器验证追加保护。
- [x] 阶段 7 OceanBase 隔离验收脚本在现有开发实例建立临时 schema 与 DML 测试账号，清理数据库对象后退出。追加保护覆盖 device inbox、门禁审计、策略审计、快照交付审计和留存策略。
- [x] Access DoorAsset/DoorPolicy 管理入口已落地，包含 DoorAsset 写入、幂等策略草稿、发布和撤销；JWT issuer/audience、scope、allowlisted azp 与 tenant_id 均受校验，开发启用条件和 API 契约记录在 `docs/api/openapi/access-service.yaml`。
- [x] 发布校验落实普通门禁撤权 SLA ≤60 秒、高安全区 ≤10 秒、消费挂失/冻结 ≤60 秒，并互锁离线缓存 TTL 不高于撤权 SLA 和最长断网窗口。
- [x] Device ACCESS inbox 支持带严格字段白名单的通用门禁审计事件，按业务 eventId 幂等，记录来源、最小人员/操作者引用、事件类型、结果、时间和哈希；拒绝未声明字段。
- [x] Access V5 增加按租户、事件类别、时间窗、门和最小身份引用检索的独立审计表与只读 HTTP 查询，scope、allowlisted azp 与 tenant_id 均受校验；路由默认关闭，OpenAPI 已补充。
- [x] 已应用的来源权限撤销在授权更新同一事务内追加确定性 REVOCATION 审计事件，并可按授权 scope 检索；重复/过期修订不会额外写撤销记录。
- [x] Access V6 增加独立凭证快照版本游标和签名包络存储。凭证签发/内容验证/版本分配/存储处于一个事务，凭证快照随权限快照通过 Device durable command 下发，设备模拟器原子应用并在 ACK 中返回各自的版本和摘要。
- [x] OceanBase 开发验证使用临时 DML 用户；审计表撤销 UPDATE/DELETE 权限并用触发器追加保护，key rotation workflow 表只开放实现状态流转需要的 UPDATE 权限。哈希链、15 年留存元数据和审计类别查询由测试覆盖。脚本临时建隔离 schema/账号并清理。S3 Object Lock 归档/恢复 API 已实现，开发兼容端点验证 COMPLIANCE 版本写入、精确版本读取、摘要验证和留存期内删除拒绝。
- [x] 开发 CA/mTLS 已覆盖可信握手、无客户端证书、未知 CA、过期叶证书拒绝，以及新旧设备证书在重叠窗口并行有效、窗口结束后旧证书拒绝。门型软件状态机通过模拟器验收，物理锁体动作不属于软件测试对象。

## 当前基线

- [x] 阶段 1 开发任务完成。
- [x] 阶段 5 开发任务完成，阶段 5 临时 PKCS12 证书握手测试作为开发 CA 运行验证基线。
- [x] 阶段 6 清单无未勾选项，不将消费终端模拟器或消费离线策略当作门禁验收证据。
- [x] 检查阶段规划、阶段 0 输入、阶段 1/5/6 清单、门禁服务/API 基线及当前 Git 工作区。
- [x] 将用户提供的人员字段、撤权目标、门资产字段、门型消防/断电/断网规则和合成规模固化为开发测试契约。
- [x] 基线检查时 `onecard-access-api` 尚无门禁契约，当前已增加待评审 DTO，access-service 有 ACCESS/VERIFICATION 事件 inbox 和通用快照策略逻辑，device-service 提供通用设备接入能力。
- [x] 对照用户给定的开发契约复核 `docs/微服务划分.md` 中 fail-closed、PSAM/SM2 和同步顺序候选设计；专用硬件方案不作为当前开发环境依赖。
- [x] 检索阶段 0、安全边界、架构、阶段 5 和现有门禁实现；使用已提供的开发需求而不把规划估算作为实际资产输入。
- [x] 按 HR 单写入、目录/IAM 认证分发、Access/终端只读消费建立来源中立开发边界。

## 准备性契约草案

- [x] 已起草 [阶段7-门禁契约草案](../docs/阶段7-门禁契约草案.md)，覆盖授权数据、快照版本/有效期、签名轮换、设备确认、恢复同步和审计要求。
- [x] `onecard-access-api` 已有来源中立权限、逐项来源修订的完整快照和签名包络 DTO。DTO 契约验证在 API 模块维护。
- [x] Access 服务已实现按来源修订原子更新权限记录，同修订重复/冲突和旧修订可区分，撤权状态会从新快照过滤。
- [x] 快照按授权时间窗和范围构建，使用左闭右开有效期。最大有效期由调用方显式提供，没有隐含默认值。
- [x] 快照范围版本游标锁定、签名和存储处于一个事务。签名失败会回滚版本分配。签名算法由调用方参数提供，Ed25519 只作为自动化测试密钥。
- [x] 已增加独立凭证快照 DTO、签名包络、本地签名验签后决策和事务化持久化；临时凭证必须为单次并且 lifecycleStateKnown，否则拒绝，按生效/失效、usedAt、revokedAt 分别判定，凭证快照与权限、消费额度快照分离。模拟控制器原子消费、usedAt 回传及重启后重复呈验拒绝均已覆盖。
- [x] 已增加独立消费额度快照 DTO、版本游标、签名和 V14 持久化。Dining delivery 按发布策略的 CNY 离线额度与独立 TTL 签发/复用，并和权限/凭证快照一起下发；Device ACK 校验三类快照版本/摘要。
- [x] Access 服务已为凭证快照实现按 tenant/scope 独立单调版本、签名和事务化持久化，并测试签名失败回滚与重复凭证引用拒绝。
- [x] 凭证快照契约测试 3 项、凭证决策测试 4 项、持久化签发测试 3 项通过，覆盖规范排序、重复引用/未知状态拒绝、签名验证、独立版本、失败回滚和临时凭证超时/已用/撤销状态区分。
- [x] 本地权限决策先校验快照 DTO 和签名，再核对租户/范围、来源、人员引用、权限引用及左闭右开有效时间。决策时间由服务端 Clock 读取，快照授权列表在构造时复制为不可变列表。未绑定门体动作，调用方仍须提供认证上下文和受控 key 信任材料。
- [x] Access 权限/三类快照、DoorPolicy、HR 游标、opaque credentialRef、审计归档和 key rotation workflow 已在 H2 及本地 OceanBase 隔离 schema 覆盖 Access V1–V18。OceanBase 脚本用 `root@sys` 创建/清理隔离 schema，再以临时最小权限账号执行验收 DML；该生产同构开发验证不要求生产租户实测。Device 能力声明迁移覆盖 V1–V18。
- [x] 固定合成规模 8,000 人、100 范围、每范围 80 条授权/凭证。全仓 clean verify 环境为 Windows amd64、Java 25.0.4.1、16 个逻辑处理器、最大堆约 4.0 GiB。最终三轮快照基准汇总权限 p50/p95/p99 为 1/2/3 ms、凭证 2/4/8 ms、消费额度 1/2/2 ms。最终模拟器 100 控制器快照 ACK p95 为 380.88 ms、恢复 p95 1,006.69 ms、补传 220 条混合事件。
- [x] 固定开发负载夹具使用 8,000 个合成人员引用和 100 个合成范围构建快照，不引用阶段 0 的未核实门数。
- [x] 任务 5–8 开发契约测试向量覆盖字段映射、版本/有效期、事件字段、恢复顺序、双 key 窗口、设备 key 状态 ACK、审计及取消回滚。失联控制器进入持久化 ABORTING 并在恢复后接收 CANCEL，期间服务继续使用旧 key。
- [x] 基于用户提供要求冻结阶段 7 开发 DTO 和事件契约；HR HTTP API 已同步更新 `docs/api/openapi/access-service.yaml` 并通过 lint/compatibility 检查。

## 开发测试输入

- [x] 任务 1 —合成 HR 事件 DTO 覆盖 `personId`、姓名、部门、人员类型、在职状态、证件引用、入离职日期和卡凭证引用；映射只输出稳定 personId 引用和范围授权，ACTIVE 以外状态撤销权限。自动测试确认非授权个人字段不进入权限 DTO。
- [x] 任务 2 —DoorAsset 五类门完整字段、V7 migration/API 和 Device 型号/固件/协议/容量发布互锁已覆盖；Master–Slave 同组固件校验由 Device V18 实现。
- [x] 任务 3 —独立 Node 模拟器按五类 DoorType 和 DoorPolicy 执行消防、断电、断网、快照有效期、单次凭证消费和恢复矩阵，共 5 项自动用例通过。
- [x] 任务 4 —固定规模 8,000 人/100 范围权限、凭证和额度快照持久化基准已完成；模拟器负载覆盖 100 控制器快照 ACK、100 控制器恢复及 220 条通行/消防/消费冻结混合审计补传。

## 开发任务

- [x] 任务 0 —阶段准入及现有实现盘点。
- [x] 任务 5 —来源中立 HR 字段映射与数据最小化测试通过。新增有界 tenant-bound batch transport、事件 ID 幂等、逐人修订游标锁、gap/stale/conflict 拒绝、整批事务回滚和 OAuth scope/caller/tenant 验证。部署方可配置 HR transport 调用此契约。
- [x] 任务 6 —权限、凭证、消费额度快照各自独立版本/签名/有效期，同一 Device durable command 原子载入并分别 ACK。模拟器验证临时凭证 usedAt 重放拒绝、额度过期和离线额度上限冻结扣款但仍允许食堂通道通行。
- [x] 任务 7 —Ed25519/摘要验签、持久化文件锁开发 key store、按租户独立 signer、新旧证书和签名 key 分离、控制器 PREPARE/PROMOTE/RETIRE/CANCEL ACK、离线超时、失败回滚及追加 KEY_ROTATION 审计已实现并通过测试。
- [x] 任务 8 —三类快照 ACK、版本/摘要绑定、超时重试、范围刷新和事件恢复重试已覆盖。S3 Object Lock 归档/恢复 API、元数据迁移和开发兼容端点实测已实现。OceanBase V1–V18 本地隔离验证通过。
- [x] 检查点 A —开发契约样例、字段映射、版本/有效期、key rotation lifecycle、设备 ACK、WORM 和审计样例通过自动化测试及 OpenAPI lint。
- [x] 任务 9 —服务边界、人员同步/三类快照 API、ACCESS/KEY_ROTATION 事件、OpenAPI 和 ADR-0017 已落地并通过契约、鉴权和兼容性检查。
- [x] 任务 10 —HR DTO 映射、batch ingest、缺失 assignment 撤权及权限作用域迁移刷新已实现并测试；人员先于 DoorPolicy 到达时首个控制器快照仍包含凭证引用，且不包含姓名、部门或证件引用。普通/高安全单人撤权到权限快照构建、下发、ACK 样本为 25 ms；8,000 权限覆盖 100 个高安全控制器的批量构建/下发/ACK 为 1,403 ms，低于 10 秒目标。API caller/scope/tenant negative tests 独立覆盖。
- [x] 任务 11 —权限/凭证/消费额度快照独立版本、签名/存储及原子 Device ACK 已实现。租户级 key rotation 服务端编排覆盖控制器发现、准备/升级 ACK、签名切换、旧 key 到期等待、撤权、失败 CANCEL 回滚和失联设备续试。
- [x] 任务 12 —Device ACCESS inbox、标准化门禁事件、受限审计检索、签名模拟器输入、门型策略动作/ACK 和乱序重连事件补传均有自动化覆盖。
- [x] 任务 13 —三类快照固定规模基准各运行 3 轮，每轮 8,000 合成人员/100 范围；最终权限 p50/p95/p99 为 1/2/3 ms，凭证为 2/4/8 ms，消费额度为 1/2/2 ms。100 控制器快照 ACK/重连和 220 条审计混合补传、8,000 权限撤权/100 高安全控制器 ACK 均通过；撤权闭环样本为 1,403 ms。20 次策略发布产生单个范围刷新行且 requested_revision 合并至 21。此处性能结论限定于记录的合成开发规模。
- [x] 检查点 B —实现、契约、API 文档、V18 迁移、OceanBase 隔离 DML、模拟性能和 S3 Object Lock 兼容端点证据已通过定向验证。

## 开发环境阶段退出验收

- [x] 开发 CA 与服务 mTLS/控制器身份链已覆盖可信、无证书、未知 CA、过期客户端证书和完整新旧设备证书握手轮换；Device mapper 另验证 CURRENT/REPLACED overlap/过期/撤销状态。
- [x] 模拟器逐门型已覆盖疏散放行、消费冻结、高安全告警、断电/断网、权限/凭证/消费额度快照过期、撤权和恢复补传；100 控制器并发批次及混合审计恢复基准通过。
- [x] 三类快照有效期、key rotation/rollback 事件、单次凭证消费、通行审计、S3 对象归档/恢复已通过定向测试。OceanBase V1–V18 与最小 DML 账号、追加保护通过本地容器验证。V12 开发策略为 1,825 天在线 + 3,650 天归档，共 5,475 天。访问快照 OAuth negative tests 通过。
- [x] 任务 14 —完成开发环境门禁行为验收和阶段退出评审。五类门型状态矩阵、权限撤权、签名轮换与失败回滚、OceanBase V1–V18 和 WORM 对象锁/恢复证据通过。
- [x] 检查点 C —阶段 7 开发退出条件逐项通过，自动化、性能和审计证据可重复。

## 验证记录

任务进入实现后，按受影响模块及依赖运行 Maven Wrapper 测试。变更 `apis` 后执行全仓 Maven 测试，并运行 OpenAPI lint/diff。记录开发 CA 指纹、模拟控制器型号/固件、门型、配置、故障注入、状态观察、结果和测试证据索引。未运行或未通过项须说明原因，不得以文档承诺替代自动化结果。

- [x] `.\mvnw.cmd --batch-mode --no-transfer-progress clean verify` 全仓 20 个模块通过，661 项测试、0 failures/errors、47 项环境门控跳过。OceanBase 和 S3 Object Lock 两个阶段 7 环境门控用例由本地独立脚本执行并通过；阶段 6 的 2 项 broker E2E 按环境门控跳过。
- [x] 阶段 7 定向回归覆盖 Access V1–V18 H2 migration、HR ingest 与数据最小化、三类快照/撤权、100 高安全控制器、服务端 key rotation 准备/升级/过期等待/拒绝回滚/超时 CANCEL、模拟器 WAL 重启、Device API/鉴权和开发 CA 握手。
- [x] `npm test --prefix tools/apigen` 通过 4 项；`npm run api:lint --prefix tools/apigen` 校验 6 份 OpenAPI 文档通过。`npm run api:diff --prefix tools/apigen -- ecba31f` 的 Access API 为 0 major、7 minor、22 patch，Device API 为 0 major、2 minor、4 patch。
- [x] `git diff --check` 通过，阶段 7 计划、清单和契约文档相对链接有效。
- [x] 阶段 6 E2E 的服务依赖 classpath、`plain` 测试类库包与默认 Boot 可执行 JAR 已通过既有全仓 clean verify；2 项 broker 环境门控用例按条件跳过。
