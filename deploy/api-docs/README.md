# API 文档站点

`build.ps1` 使用仓库锁定的 Redocly CLI 从 `docs/api/openapi/` 生成可离线浏览的 HTML 页面，并复制原始 YAML 契约。生成文件位于忽略目录 `site/`，不提交到仓库。

```powershell
npm ci --prefix tools/apigen
.\deploy\api-docs\build.ps1
```

Compose 的 `api-docs` profile 提供静态文档服务。默认绑定 loopback；在开发服务器部署时将 `API_DOCS_BIND_IP` 设置为服务器内网地址。文档 UI 不执行接口请求。
