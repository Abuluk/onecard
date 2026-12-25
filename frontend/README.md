# 一卡通前端

Vue 3 + TypeScript + Vite。普通门户按登录角色进入个人服务或综合管理，导航只显示当前角色的功能。门禁工作区可通过独立构建单独部署。功能范围、API 草案、身份边界和分期见[前端开发方案](../docs/前端开发方案.md)。

## 本地运行

```powershell
npm install
Copy-Item .env.example .env.local
npm run dev
```

打开 `http://127.0.0.1:5173`。普通门户的演示模式为个人服务和综合管理提供本地样例数据，页面操作不会提交后端。真实登录后默认进入个人服务工作区，顶栏会列出当前账号具有的自助台、综合管理和门禁管理工作区，账号具有多个身份时可直接切换。综合管理要求 `onecard-admin`，门禁管理要求 `onecard-access-admin`，门禁路由仍要求 Keycloak 登录并校验角色。

门禁服务独立部署时，复制 `.env.standalone.example` 为 `.env.standalone.local`，再运行 `npm run dev:standalone`。独立模式只生成门禁工作区，要求 Keycloak 登录并从独立门禁服务、设备服务读取和维护数据。门禁管理员需具有 `onecard-access-admin` 或 `onecard-admin` realm role，租户 ID 需与后端配置一致。设备注册表位于“设备管理”，开发协议联调位于单独的“开发模拟器”，后者保留本机 mTLS 协议测试和浏览器模拟控制器回执功能。

本地 Gateway 代理目标为 `http://127.0.0.1:8081`。门禁工作区首次打开时会按需初始化 Keycloak，须配置浏览器可访问地址、公开客户端和回调地址。独立门禁示例使用 Vite 同源代理转发到本机门禁服务和设备服务。

## 校验

```powershell
npm run type-check
npm run test:unit
npm run lint
npm run build
npm run build:standalone
```

独立门禁构建输出到 `dist-standalone/`。

运行环境要求见 `package.json` 的 Node.js engines。生产部署应把 SPA 与 Gateway 放在受控的同源 HTTPS 入口后。
