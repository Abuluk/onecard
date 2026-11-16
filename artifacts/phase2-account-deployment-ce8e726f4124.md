# 阶段 2 账户服务部署记录

- 环境：`admin1@192.168.0.41` 开发服务器，Java 25；现有 OceanBase、RocketMQ 和数据卷保留。
- 部署 JAR 的 SHA-256：`ce8e726f41244c5998e33460cbde48c7a22d9829199423eab736e8992525f33f`。远端发布目录为 `/home/admin1/onecard-dev/phase2/releases/account-ce8e726f4124`，镜像为 `onecard-dev/account-service:phase2-ce8e726f4124`。
- 顺序更新现有容器 `onecard-dev-account-pool20-phase2`、`onecard-dev-account-phase2` 和 `onecard-dev-account-clockfix-phase2`；重启后均检查健康状态和 JAR 摘要。每个容器保留上一版 `/app/app-before-ce8e726f4124.jar`，旧镜像也保留；`phase2` 和 `phase2-clockfix` 标签指向新镜像。
- 部署前全仓 JDK 25 `clean verify` 通过；[OceanBase 回归](oceanbase-smoke-e14fd553221e/migration-2.log)运行 31 项测试且无跳过，覆盖提交前后进程崩溃、事务中连接中断恢复和同键重试。真实 broker 停止恢复见[故障报告](phase2-rocketmq-fault-a33dd5f426b6/report.md)。
- 本版本合并账本借贷分录插入，复用已锁定的卡账户和余额行，并要求 RocketMQ 发送结果为 `SEND_OK` 才确认发布。正常业务仍采用同一数据库事务和复式分录。
- 该部署及短时回归不构成 30 分钟性能、真实下游消费者去重或生产启用验收。
