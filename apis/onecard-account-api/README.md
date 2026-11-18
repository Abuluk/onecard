# onecard-account-api

账户服务的跨服务契约模块。`AccountServiceClient` 和 `api/dto` 中的请求、响应类型
供内部服务调用账户服务；其中 `*VO` 是内部响应契约，不是前端展示模型。领域实现
由 `services/onecard-account-service` 持有，面向前端的请求 DTO 和响应 VO 在服务中独立维护。

当前账户、卡、资金和预留等内部 HTTP 接口的权威文档见
[`docs/api/openapi/account-service.yaml`](../../docs/api/openapi/account-service.yaml)。
