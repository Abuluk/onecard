# 阶段 2 索引大小基线

2026-11-16 在 `192.168.0.41` 的开发 OceanBase 4.4.2、`onecard_account_perf` schema 只读采样。该环境保存合成测试数据，不代表生产数据分布。计数：操作 234,913、journal 229,216、分录 458,432、outbox 234,913；采样时待投递为零。计数和大小查询并非同一事务快照。

| 对象 | 类型 | DATA_SIZE 字节 |
| --- | --- | ---: |
| account_operation | 表 | 33,208,711 |
| account_outbox | 表 | 29,407,778 |
| account_audit | 表 | 17,371,492 |
| account_journal | 表 | 12,313,068 |
| account_journal_line | 表 | 7,680,474 |
| idx_account_journal_line_ledger | 索引 | 7,118,863 |
| idx_account_audit_entity | 索引 | 6,582,143 |
| uq_account_outbox_operation_event | 索引 | 6,237,754 |
| idx_account_audit_operation | 索引 | 6,235,830 |
| uq_account_journal_operation | 索引 | 6,081,438 |
| idx_account_outbox_delivery | 索引 | 4,724,870 |
| idx_account_operation_account | 索引 | 4,106,605 |
| uq_account_source_ref | 索引 | 2,539,696 |
| idx_account_operation_original | 索引 | 2,267,347 |

大小来自租户视图 `oceanbase.DBA_OB_TABLE_LOCATIONS` 与 `oceanbase.DBA_OB_TABLET_REPLICAS` 按 tablet 和服务地址关联、限定目标库和 leader，再按对象汇总 `DATA_SIZE`。该值受压缩、合并和存储状态影响，不等于操作系统总占用。后续应在记录相同配置、数据分布和合并状态的多个数据规模下重复采样并结合查询延迟；单次快照不能得出增长曲线或容量结论。

## 第二次采样

2026-11-16 17:03:08 使用相同视图和目标库再次采样：操作 255,396、journal 249,675、分录 499,350、outbox 255,396，较首次分别增加 20,483、20,459、40,918 和 20,483。OceanBase 实例/租户内存及缓存阈值已恢复 6G/2G/4G；大合并视图显示 `IDLE`、无错误和暂停，最近一次大合并结束于 10:30:31。首次采样未记录大合并状态，因此两次不可视作严格同存储状态。

| 对象 | 首次 DATA_SIZE 字节 | 再次 DATA_SIZE 字节 |
| --- | ---: | ---: |
| account_operation | 33,208,711 | 33,280,712 |
| account_outbox | 29,407,778 | 29,488,783 |
| account_audit | 17,371,492 | 17,415,790 |
| account_journal | 12,313,068 | 12,364,949 |
| account_journal_line | 7,680,474 | 11,306,135 |
| idx_account_journal_line_ledger | 7,118,863 | 10,197,897 |
| idx_account_outbox_delivery | 4,724,870 | 4,738,930 |

这些是 tablet 视图报告的大小，不保证包含所有内存中的最近写入；压缩、合并和采样时刻不同均会影响变化值。两次采样只能提供观察点，不能按差值外推每笔存储成本、增长曲线或生产容量。需在受控、可比合并状态下继续采样，并测量对应查询延迟。

## 第三次采样

2026-11-16 21:43:39 在热点长测后及事件排空后采样：操作 376,727、journal 371,006、分录 742,012、outbox 376,727。实例/租户内存和缓存阈值已恢复 6G/2G/4G；大合并视图仍为 `IDLE`、无错误和暂停，最近一次大合并结束于 10:30:31。计数与对象大小并非同一事务快照。

| 对象 | DATA_SIZE 字节 |
| --- | ---: |
| account_operation | 46,614,406 |
| account_outbox | 40,300,088 |
| account_audit | 25,321,427 |
| account_journal | 17,827,963 |
| account_journal_line | 19,414,296 |
| idx_account_journal_line_ledger | 15,570,086 |
| idx_account_outbox_delivery | 6,994,974 |

数据写入和内存刷盘状态与前次不同；此观察仍不能换算为单笔存储成本或生产增长曲线。
