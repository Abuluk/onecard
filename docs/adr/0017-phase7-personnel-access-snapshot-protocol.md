# ADR-0017：阶段 7 人员接入、门禁快照和设备确认

**状态**：开发验收采用
**日期**：2026-12-10

## 背景

阶段 7 需要把 HR 单写入方的人员状态和完整门禁授权集同步到 Access 服务，再以可靠设备命令下发权限、凭证和消费额度三类独立快照。开发环境须使用合成人员和测试 CA，同时保持服务边界、安全校验和设备协议可由证书/信任根替换复用。

## 决策

1. HR 每人维护单调修订号并作为人员主档唯一写入方。Access 提供启用条件关闭的 tenant-bound batch ingest API。请求包含一个 HR 人员事件及该人员完整期望的 permission/scope/validity 集合。姓名、部门、证件引用不落在 Access 权限表、审计事件或设备数据。opaque credentialRef 单独保存于每人/范围凭证映射，并只进入凭证快照；撤权时移除引用并签发新凭证快照，追加 REVOCATION 审计事件。
2. API 以事件 UUID 和 canonical payload digest 做自然幂等。摘要只覆盖 Access 消费的数据，包括来源修订、在职状态、入离职日期、opaque credentialRef 和完整授权集合。姓名、部门、人员类型和证件引用不进入摘要，避免建立未使用个人字段的确定性哈希索引。credentialRef 必须是上游生成的高熵不透明引用，接口拒绝把原始卡号定义为该字段。数据库在事务中锁定 `(tenant, sourceSystem, personId)` 修订游标。相同 UUID、personId 和摘要重试返回原结果，异摘要或 personId 冲突。修订号不递增或存在缺号时拒绝整个 batch，由来源补传缺失事件后重放。
3. 每个事件在一个事务内同步所有期望权限、撤销缺失授权、写入受限 event inbox 并推进 cursor。权限变更触发所有相关 scope 的快照刷新。权限身份为 tenant/source/person/permission，scope 变化刷新旧、新两个范围。
4. 每门下发命令包含独立签名的权限快照、凭证快照和消费额度快照。三类快照使用各自版本游标与 TTL，但控制器在同一 journal 记录中验证并原子应用。ACK 必须分别返回提供的每类快照版本和 digest，Access 仅在全部匹配后标记命令已应用。
5. 食堂离线额度使用 CNY 分单位 long 表示，服务端从已发布 DoorPolicy 的离线消费上限生成有有效期的签名额度快照。模拟控制器在网络中断时原子累计本地 debit，额度耗尽或快照过期时冻结扣款授权，安全通道仍允许通行。消防输入独立优先，疏散通行保持释放。
6. 人员同步 API 需要 `onecard.access.personnel-sync.write`、allowlisted `azp`、匹配 path 的 `tenant_id`。开发和生产 feature flag 默认关闭。API/DTO/schema 同步维护在 OpenAPI。

## 后果

- HR 缺号不会被静默跳过，可按事件顺序补传。批次中的后续失败会回滚先前事件、授权/凭证映射及快照变更。
- complete desired assignment set 可以表达移除授权，来源方需在同一事件携带完整授权集合。
- 运行时新增 V15 inbox/cursor、V14 消费额度快照表和 V16 每人/范围凭证映射。应用服务账号仅需必要读写权限。
- 消费额度更新可以和权限/凭证快照共同使用 Device command 投递和原子确认。
- 开发 CA/模拟控制器只能证明软件状态机和协议行为，不能证明实际机械锁动作。
