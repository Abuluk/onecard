# 一卡通前端

Vue 3 + TypeScript + Vite SPA，提供个人服务、综合管理和门禁管理三个独立工作区。功能范围、API 草案、身份边界和分期见[前端开发方案](../docs/前端开发方案.md)。

## 本地运行

```powershell
npm install
Copy-Item .env.example .env.local
npm run dev
```

打开 `http://127.0.0.1:5173`。演示模式展示个人服务、综合管理和门禁管理三个工作区，使用本地样例数据，页面操作不会提交后端。工作区可从顶栏切换。个人服务包含余额、流水、充值、卡片挂失/解挂、预约领卡、旧卡激活、卡片校正、限额和密码设置。综合管理含账户、餐券、商户、补助、清算、退款、渠道、权限和审计页面。门禁管理含门组与人员授权，支持把人员加入教学楼门组并模拟刷卡判定；设备模拟器入口也保留在该工作区。真实设备联调时需将 `VITE_DEMO_MODE` 设为 `false`、配置本机 Keycloak，并使用具有 `onecard-admin` 权限的账户登录。门禁界面已与综合管理导航分开，现有后端门禁接口和模拟器仍沿用 `onecard-admin` 服务端授权。

本地 Gateway 代理目标为 `http://127.0.0.1:8081`。切换到真实身份前，须配置 Keycloak 浏览器可访问地址、公开客户端和回调地址。门户 API 尚未完成时，真实模式不会展示样例余额或流水。开发环境网关仍需对每个新 API 路径和方法进行授权配置。

## 校验

```powershell
npm run type-check
npm run test:unit
npm run lint
npm run build
```

运行环境要求见 `package.json` 的 Node.js engines。生产部署应把 SPA 与 Gateway 放在受控的同源 HTTPS 入口后。
