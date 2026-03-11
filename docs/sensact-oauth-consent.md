# Sensact OAuth Consent 设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-app-product-design.md](/Users/luolingfeng/Sensact/docs/sensact-app-product-design.md)
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)

## 1. 目标

这份文档定义 `Supabase OAuth Server` 的 consent UI 在 `Sensact` 里的职责和最小实现要求。

它解决三个问题：

1. 用户在 remote MCP 授权时看到什么
2. consent 页面如何读取授权请求并做 approve / deny
3. v1 需要什么程度的 scopes 和风险提示

## 2. 当前固定配置

当前 `Supabase Auth` 配置采用：

- `site_url`
  - `https://www.sensactagent.com`
- `authorization_url_path`
  - `/oauth/consent`
- `allow_dynamic_registration`
  - `true`

因此浏览器授权 UI 的宿主路径固定为：

```text
https://www.sensactagent.com/oauth/consent
```

生产环境只替换 host，不替换 path 语义。

## 3. 页面职责

consent 页面必须完成：

- 读取当前 OAuth authorization request
- 展示 requesting client 基本信息
- 展示 `Sensact MCP Server` 将获得的访问范围
- 明确提醒“同一用户下所有已登录设备默认对该 MCP 会话可见”
- 允许用户 `Approve` 或 `Deny`
- 将结果写回 `Supabase Auth` OAuth admin API

v1 不要求：

- per-device 勾选授权
- per-capability 勾选授权
- group / workspace 级 scope 切换

## 4. 用户看到的信息

v1 页面最少展示：

- client name
- redirect URI hostname
- resource name
  - `Sensact MCP Server`
- 访问说明
  - 读取当前用户的设备列表
  - 读取设备 capability inventory
  - 向当前用户的设备发起 capability 调用
  - 读取当前用户的 artifact
- 风险提示
  - 高风险能力仍可能在调用阶段需要额外确认

建议页面文案：

> This app will be able to discover and control devices signed in to your Sensact account.

## 5. 建议 scope 模型

v1 不做复杂 scope enforcement，但 consent 页面仍应使用稳定 scope 文案：

- `sensact.devices.read`
- `sensact.devices.invoke`
- `sensact.artifacts.read`

这些 scope 在 v1 的主要作用：

- 给用户可读的授权说明
- 给后续 v2/v3 scope enforcement 预留稳定命名

v1 数据隔离仍主要依赖：

- `Supabase Auth` identity
- `user_id` 作用域
- `Postgres RLS`

## 6. 客户端交互

当前实现按 Supabase 官方 SDK 走浏览器侧 OAuth API，不需要自建 admin action：

1. 页面通过当前用户 session 调用 `supabase.auth.oauth.getAuthorizationDetails(authorizationId)`
2. 若返回 `redirect_url`，说明 consent 已存在，页面直接跳回 OAuth client
3. 若返回 `authorization_id`、`client`、`scope` 等字段，页面展示 consent UI
4. 用户点击允许后调用 `supabase.auth.oauth.approveAuthorization(authorizationId, { skipBrowserRedirect: true })`
5. 用户点击拒绝后调用 `supabase.auth.oauth.denyAuthorization(authorizationId, { skipBrowserRedirect: true })`
6. 页面拿到 `redirect_url` 后显式跳回 OAuth client

当前仓库中的实现位置：

- [main.ts](/Users/luolingfeng/Sensact/services/oauth-consent-app/src/main.ts)
- [consent-model.ts](/Users/luolingfeng/Sensact/services/oauth-consent-app/src/lib/consent-model.ts)

关键约束：

- 页面只使用 `anon key + 当前用户 session`
- 不需要 service role，也不暴露 admin credential
- 未登录用户先在 consent 页面完成登录，再继续 OAuth authorization

## 7. 页面状态

最少支持以下状态：

- `loading`
  - 正在读取 authorization details
- `ready`
  - 展示 client、resource、scope、风险提示
- `approving`
  - 提交 approve 中
- `denying`
  - 提交 deny 中
- `success`
  - 等待浏览器回跳
- `error`
  - authorization id 无效、已过期、请求不匹配

## 8. 风险边界

consent 页面只做 OAuth 级授权，不替代调用时风控。

因此：

- consent 成功不代表所有 capability 都能无条件执行
- `vision.camera_capture`、`device.screen_capture` 之类能力仍可能在 device runtime 或 MCP 调用阶段被拒绝
- v3 的高风险 `action` 能力需要额外确认，不应只靠一次 OAuth consent 放开

## 9. v1 验收标准

一个新工程师应能根据本文完成：

1. 在生产 web 应用里实现 `/oauth/consent`
2. 正确读取 Supabase authorization request
3. 正确 approve / deny
4. 让 remote MCP 客户端完成一次标准授权
5. 授权完成后调用 `list_devices`
