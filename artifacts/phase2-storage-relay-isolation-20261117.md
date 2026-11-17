# 阶段 2 事务等待和 relay 隔离对照

## 环境

- 服务器 `192.168.0.41`，OceanBase 4.4.2、Java 25、RocketMQ 5.3.1；业务与 relay 是不同容器和连接池，共享 OceanBase 与 RocketMQ。
- 测试前空闲时 `/proc/pressure/io` 的 some avg10 约 16%，不是单个数据库请求的等待比例。虚拟机仅发现一块 512G `QEMU HARDDISK`，`/dev/sda2` 承载系统、Docker 卷、OceanBase 数据和日志；这不是对底层物理磁盘类型的证明。
- 每轮均临时使用 7G 实例内存、3G 租户内存、1G 缓存阈值；相同 1,796 个合成账户、四站点均匀分布、92/7/1、3,200 笔/分钟、2,500 个 VU，两分钟，每次新建未退款的原交易。
- 数据库事务持久性未关闭。测试为顺序观察，缓存、压实、共享主机负载及积压状态可能变化，不能独立证明单个因素的因果影响。

## relay 对照

| 条件 | 完成 | 失败/丢弃/中断 | p95 | 结束待投递 | 账务快照 |
| --- | ---: | --- | ---: | ---: | --- |
| [relay 开启](phase2-account-performance-804fccca1a584c5a94b54ef55a2f0ea5/report.md) | 6,401 | 0/0/0 | 14.32 秒 | 4,670 | 无差异 |
| [relay 停止](phase2-account-performance-d60a453127f94e77bdebbea1f21cadb8/report.md) | 6,401 | 0/0/0 | 0.77 秒 | 6,401 | 无差异 |

- 停止 relay 时业务事务仍写入 outbox；测试后恢复 relay，6,401 条待投递最终排空。该样本支持继续调查 relay 和业务事务对共享数据库资源的竞争，不能据此关闭 relay 或认定差异全部由 relay 造成。
- relay 开启时连接池采样出现 20/20 活跃和 180 等待。`GV$OB_ACTIVE_SESSION_HISTORY` 用户租户 25 秒窗口中提交等待样本最高，例如一次 `tx commiting wait` 416 样本；同时出现 `palf write` 和 `db file data read`。关闭 relay 后同类采样仍可见提交等待，例如一次 231 样本。活动会话样本包括后台线程，不等同于请求延迟占比。
- 各轮 `GV$OB_LOCKS` 单点查询没有观察到等待者，不代表整个期间没有行锁等待。详细窗口和主机 I/O pressure 见 [relay 开启采样](phase2-diagnostic-relay-on-samples.log)、[relay 停止采样](phase2-diagnostic-relay-off-samples.log)。采样进程结束时因远程 shell 多余回车返回非零，之前已输出的六轮样本保留，测试本身正常完成。

## 事务日志 I/O 隔离试验

OceanBase 参数 `clog_io_isolation_mode=2` 的数据库参数说明为启用日志 I/O 隔离；这不是增加独立物理磁盘，也未改变持久化设置。

| 条件 | 完成 | 失败/丢弃/中断 | p95 | 结束待投递 | 账务快照 |
| --- | ---: | --- | ---: | ---: | --- |
| [隔离开启，第 1 次](phase2-account-performance-6d7f6cf9215447dbabd9bd7a24d4df76/report.md) | 6,401 | 0/0/0 | 1.79 秒 | 2,113 | 无差异 |
| [隔离开启，第 2 次](phase2-account-performance-1b897670e8da4d02a37243c513e6abeb/report.md) | 6,400 | 0/0/0 | 0.42 秒 | 2,419 | 无差异 |
| [切回默认模式](phase2-account-performance-32549e0ed35749a69faca346fbdb8f3f/report.md) | 6,401 | 0/0/0 | 0.78 秒 | 2,987 | 无差异 |

切回默认后延迟仍低，顺序样本不足以证明隔离参数有改善，因此恢复默认模式。隔离开启首轮的数据库采样见 [采样日志](phase2-diagnostic-clog-isolation-samples.log)。

## 数据库后台与恢复

- `GV$OB_COMPACTION_PROGRESS` 显示用户租户当天 major merge 于 10:00:12 开始、10:15:00 完成，本轮 10:46 之后的对照不在该 major merge 窗口。对照期间另有 mini/minor merge，不能仅根据作业计数推断其对性能的贡献。
- 测试后确认 outbox `PENDING=0`、`MANUAL_REVIEW=0`，业务连接池活跃和等待均为 0，relay 健康。数据库恢复实例 6G、租户 2G、缓存阈值 4G、`clog_io_isolation_mode=1`；容器和数据保留。
- 后续需要独立持久 SSD 或其他可控存储来测试日志与数据的物理 I/O 隔离，并继续对照同一目标负载下的业务 p95/p99、数据库提交等待、投递积压及恢复时间。单盘共享环境下暂不能宣布该措施有效或阶段退出通过。
- 用户随后确认暂时无法增加磁盘，继续使用现有磁盘；[单盘长测](phase2-account-performance-86afeb69e4594dc08beeab558a49706e/context.md)继续记录了提交、设备 I/O 与投递积压，不能替代物理隔离对照。
- [虚拟磁盘调度器试验](phase2-account-performance-02da3e379723452fbb1feae151cf13cf/context.md)将 `mq-deadline` 临时切至 `none` 后，队列深度由 64 变 32；2 分钟运行完成 6,400 次，p95 12.46 秒。恢复 `mq-deadline`/64 后同参数邻近复测完成 6,401 次、p95 6.37 秒；保留默认调度器。两轮顺序样本只支持不更改参数，不能证明物理 I/O 原因。
