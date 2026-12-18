# 一卡通前端

Vue 3 + TypeScript + Vite SPA，包含用户自助服务和运营管理两个路由工作区。功能范围、API 草案、身份边界和分期见[前端开发方案](../docs/前端开发方案.md)。

## 本地运行

```powershell
npm install
Copy-Item .env.example .env.local
npm run dev
```

打开 `http://127.0.0.1:5173`。默认使用内置样例数据，页面顶部有演示模式提示，充值等操作不会提交后端。通过顶栏的工作台切换入口可在用户和管理员演示工作区之间切换。

本地 Gateway 代理目标为 `http://127.0.0.1:8081`。切换到真实身份前，须配置 Keycloak 浏览器可访问地址、公开客户端和回调地址。门户 API 尚未完成时，真实模式不会展示样例余额或流水。开发环境网关仍需对每个新 API 路径和方法进行授权配置。

## 校验

```powershell
npm run type-check
npm run test:unit
npm run lint
npm run build
```

运行环境要求见 `package.json` 的 Node.js engines。生产部署应把 SPA 与 Gateway 放在受控的同源 HTTPS 入口后。
