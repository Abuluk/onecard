# relay 串行版本回滚

- 性能优化规则下回退 50 条批次：30 分钟 p95 19.58 秒、结束快照 3,992 条积压，峰值约 4,196 条，未证明优于既有基线。
- 串行 JAR SHA-256：`f510632ebad5e9d213d9bc09086e419f9c9f5a48d38015f808f86a4d64b6704a`；容器：`onecard-dev-account-phase2`；健康状态 UP。
- 远端发布目录：`/home/admin1/onecard-dev/phase2/releases/relay-serial-f510632ebad5`，含当前包和回滚前批次 50 包。
- 长时运行账务无差异，停止写入后 outbox 约 3 分钟排空。
