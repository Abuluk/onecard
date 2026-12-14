# API 文档站点

文档站点通过 Nginx 反向代理到开发环境 Gateway 的 `/doc.html`。Springdoc 从各业务服务的 Controller 生成运行时接口定义，Knife4j 在 Gateway 汇总展示。

Compose 的 `api-docs` profile 提供对外文档入口，默认绑定 loopback；在开发服务器部署时将 `API_DOCS_BIND_IP` 设置为服务器内网地址。Gateway 仅在 `dev` profile 启用文档聚合。开发配置默认拒绝业务 API，Knife4j 页面可浏览接口，调试请求仍受 Gateway 和业务服务现有鉴权控制。
