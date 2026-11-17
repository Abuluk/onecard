# 阶段 2：单语句条件认领实验

## 问题与候选

4G 租户、60 连接池下的原串行 relay 两分钟负载仍积压 5,044 条，见[基线与采样](phase2-relay-pool60-batching-20261117.md)。原认领路径每十条执行十次 JDBC UPDATE；本候选仅合为一次多行条件更新，不增加预先锁行查询，认领/确认批次仍均为 10。连接池、租户内存、持久性、60 秒租约、尝试次数保护、发送与确认流程均保留。

每个候选同时匹配事件 ID、观测尝试次数、PENDING 和数据库时钟到期条件。更新数等于候选数才提交并发送全部；零行不发送；部分命中先回滚，再逐条条件认领，避免把其他 relay 的事件当成本次所有。更新异常和非法计数回滚，不发送。与此前额外 SELECT FOR UPDATE 的实验不同，正常路径不增加数据库读取。

## 正确性与构建

- [RED 记录](phase2-relay-cas-red.log)：旧实现下三项用例失败，包括 21 条事件实际执行 21 次认领语句、超过三条预算。
- [本地回归](phase2-relay-cas-h2.log)：33 项，30 通过、3 项外部故障条件跳过；涵盖部分竞争回滚、失败回滚、同快照双 relay、租约恢复和旧尝试确认保护。
- [Java 25 全仓 clean verify](phase2-relay-cas-full-verify.log)通过；外部依赖按独立记录验收。
- [独立 OceanBase 回归](phase2-relay-cas-oceanbase-test.log)：schema `onecard_relay_it_a4650192d9d3`，33 项全部通过、无跳过，显式启用进程崩溃与连接中断测试。隔离 schema 保留，没有清理性能库。运行较慢期间线程栈定位于测试间清理的 JDBC 等待，最后正常完成，不能据等待样本认定新认领死锁。
- [变异测试](phase2-relay-cas-mutation.log)：把“部分更新需回滚”的比较取反，部分认领回归失败；源码随后从原字节恢复，错误实现未打包部署。
- [OceanBase 执行计划](phase2-relay-cas-plan-20261117.txt)的双事件样例通过主键 TABLE GET 取行，没有额外锁行查询或全表扫描；不能替代实际负载。

候选 JAR SHA-256 为 `de8c41575dd6e726e1fa888681f5b15fce12837d5d3840440c5e7b1fa54554de`，预上传至远端 `/home/admin1/onecard-dev/phase2/releases/relay-cas-de8c41575dd6/app.jar`。

[真实 broker 停机恢复](phase2-rocketmq-fault-2ba967b99fc6/report.md)通过：H2 与远端复用的隔离 broker，101 个资金事件全部收到，稳定 ID 重试及测试专用 inbox 去重通过。该结果不代替未来业务消费者的集成验证。测试后停止隔离 broker/nameserver，保留容器和数据。尚待部署性能验证，目前不能声称吞吐改善。

## 开发凭据轮换

读取配置时的命令引号错误导致两组开发性能库密码出现在工具输出；已轮换 `onecard_perf_app` 和 `onecard_perf_migrator`，并验证旧密码均失效。没有更改权限或数据库内容。

11 个保留的账户容器均补入 `/app/config/application-dev.properties` 密码覆盖；仅两个原本运行的账户容器停启，两者健康恢复。新凭据只在服务器受限文件 `/home/admin1/onecard-dev/phase2/credentials/account-db.json` 及受限配置文件中保存，不写入仓库。容器原有环境变量中的旧密码已失效，后续不得继续从旧变量克隆有效凭据。

`scripts/phase2-performance-runtime-bootstrap.ps1` 优先读取新凭据文件，未轮换环境沿用原路径；PowerShell 解析和服务器 `bash -n` 均通过。轮换发生在性能对照前，未改 JAR、连接池或数据库资源参数。
