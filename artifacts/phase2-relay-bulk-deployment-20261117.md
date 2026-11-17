# 成组认领 relay 开发环境试部署

- JAR SHA-256：`ee6d3cd80dfad305618fde56493eee3d3e6f7b83594e5cf7269821e729ea207d`。
- 现有容器：`onecard-dev-account-phase2`，数据及环境不变；健康状态 UP。
- 远端版本及备份目录：`/home/admin1/onecard-dev/phase2/releases/relay-bulk-ee6d3cd80dfa`（`app.jar` / `app-before.jar`）。
- Java 25 全仓 clean verify、独立 OceanBase 回归、真实 RocketMQ 停机恢复通过后部署。
- 本次为性能对照试部署，尚未批准阶段退出。
