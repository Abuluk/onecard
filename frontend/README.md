# 一卡通前端

Vue 3 + TypeScript + Vite SPA，提供个人服务、综合管理和门禁管理三个独立工作区。功能范围、API 草案、身份边界和分期见[前端开发方案](../docs/前端开发方案.md)。

## 本地运行

```powershell
npm install
Copy-Item .env.example .env.local
npm run dev
```

打开 `http://127.0.0.1:5173`。演示模式为个人服务和综合管理提供本地样例数据，页面操作不会提交后端。门禁管理工作区始终要求 Keycloak 登录，并从门禁服务和设备服务读取、维护真实数据。门禁管理员需具有 `onecard-access-admin` 或 `onecard-admin` realm role，租户 ID 需与后端配置一致。设备注册表位于“设备管理”，开发协议联调位于单独的“开发模拟器”，后者保留本机 mTLS 协议测试和浏览器模拟控制器回执功能。

本地 Gateway 代理目标为 `http://127.0.0.1:8081`。门禁工作区首次打开时会按需初始化 Keycloak，须配置浏览器可访问地址、公开客户端和回调地址。独立门禁示例使用 Vite 同源代理转发到本机门禁服务和设备服务。

## 校验

```powershell
npm run type-check
npm run test:unit
npm run lint
npm run build
```

运行环境要求见 `package.json` 的 Node.js engines。生产部署应把 SPA 与 Gateway 放在受控的同源 HTTPS 入口后。
