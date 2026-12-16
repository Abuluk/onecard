# 阶段 9 通知队列本地基线

## 运行环境

- 运行日期：2026-12-16
- 操作系统：Windows 11 amd64
- Java：25.0.4.1
- 可用处理器：16
- JVM 最大堆：4,257,218,560 bytes
- 存储：H2 2.4，MySQL 兼容模式，内存数据库
- Provider：fake SMS，成功结果
- Worker：16 并发，Hikari 最大连接数 16
- 数据集：100 个预热任务，1,000 个计量任务

## 结果

`NotificationDeliveryWorkloadBaselineTest` 预先写入 1,100 个不同聚合的已发布通知任务，顺序处理 100 个预热任务后，以 16 个工作线程并发排空 1,000 个任务。单任务延迟包括任务 claim、模板渲染、fake provider 调用、attempt 写入和状态更新。

| 指标 | 结果 |
|---|---:|
| 排空时间 | 507 ms |
| 吞吐量 | 1,971.29 deliveries/s |
| 单任务延迟 p50 / p95 / p99 | <1 ms / 2 ms / 4 ms |
| Provider/处理失败 | 0 |
| 超时 | 0 |
| 进程 CPU 时间 | 4,484 ms，约 8.8 个逻辑处理器在 507 ms 窗口内平均忙碌 |
| GC | 7 次，累计 13 ms |
| 堆使用量变化 | +49,509,400 bytes |
| Hikari 完成后活动/空闲连接 | 0 / 16 |
| 完成后通知积压 | 0 |

## 测量边界

该测试测量本地 H2 下通知任务 claim、模板、provider 和结果写入的处理吞吐。它不包含 RocketMQ 网络传输、OceanBase、真实供应商 HTTP、容器资源限制及长时间稳态。此基线用于回归比较，不能作为生产容量或供应商配额承诺。

运行命令为 `.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-notification-service -am -Dtest=NotificationDeliveryWorkloadBaselineTest '-Dsurefire.failIfNoSpecifiedTests=false' test`。
