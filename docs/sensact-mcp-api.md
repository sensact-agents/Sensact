# Sensact MCP API 设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-app-product-design.md](/Users/luolingfeng/Sensact/docs/sensact-app-product-design.md)
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-service-internals.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-service-internals.md)
  - [sensact-oauth-consent.md](/Users/luolingfeng/Sensact/docs/sensact-oauth-consent.md)
  - [sensact-artifact-access-policy.md](/Users/luolingfeng/Sensact/docs/sensact-artifact-access-policy.md)
  - [sensact-media-session-contract.md](/Users/luolingfeng/Sensact/docs/sensact-media-session-contract.md)

## 1. 目标

这份文档定义 `Sensact MCP Server` 在产品和实现之间的接口契约，重点回答：

1. remote MCP 客户端如何认证
2. `MCP` 暴露哪些 tools
3. 每个 tool 的输入、输出和错误约定是什么
4. v1 如何支持 one-shot capability invocation
5. v2/v3 如何在同一接口模型上扩展

## 2. 部署与入口

v1 固定部署方式：

- MCP server URL 指向 `Supabase Edge Function`
- 逻辑角色是 `Supabase-hosted MCP Gateway`
- 工具调用通过同一入口暴露

示意 URL：

```text
https://<project-ref>.supabase.co/functions/v1/mcp
```

受保护资源 metadata 入口：

```text
https://<project-ref>.supabase.co/functions/v1/mcp/.well-known/oauth-protected-resource
```

OAuth authorization server metadata 入口：

```text
https://<project-ref>.supabase.co/auth/v1/.well-known/oauth-authorization-server
```

部署约束：

- `mcp` function 必须以 `--no-verify-jwt` 部署，认证挑战要由 gateway 自己返回
- 未认证请求返回 `401` 时，必须带 `WWW-Authenticate: Bearer ... resource_metadata="..."` header
- remote MCP 客户端优先使用 `WWW-Authenticate` 中的 `resource_metadata` URL 完成 protected resource discovery

## 3. 认证模型

### 3.1 标准认证方式

v1 只支持 `remote MCP + Supabase OAuth`。

认证流程固定为：

1. 客户端发现 MCP server
2. 若客户端未携带 token，请求收到 `401 + WWW-Authenticate`
3. 客户端从 `resource_metadata` 发现 protected resource metadata
4. 客户端再从其中的 `authorization_servers` 发现 Supabase OAuth metadata
5. 用户在浏览器中完成 Supabase 登录与授权
6. 客户端获取 access token / refresh token
7. 客户端带着 OAuth 身份访问 MCP server
8. Edge-hosted MCP Gateway 将 OAuth identity 解析为当前 `user_id`

### 3.2 不再作为主路径的方式

以下方式不再作为 v1 主路径：

- 用户手动注入 `Supabase access token`
- 自定义 `MCP access token` 交换层
- API key 驱动的 MCP 登录

### 3.3 会话约束

`MCP Session` 建立后默认拥有：

- 当前用户的设备可见范围
- 当前用户的 artifact 可读范围
- 当前用户的 job 结果可读范围

v1 不支持：

- 跨用户设备访问
- per-agent 限制某一部分设备
- 基于 group 的作用域切换

### 3.4 Protected resource metadata

`Sensact MCP Server` 作为 protected resource，最少暴露以下 metadata：

```json
{
  "resource": "https://<project-ref>.supabase.co/functions/v1/mcp",
  "authorization_servers": [
    "https://<project-ref>.supabase.co/auth/v1"
  ],
  "bearer_methods_supported": ["header"],
  "resource_name": "Sensact MCP Server"
}
```

说明：

- `resource` 是 MCP server URL
- `authorization_servers` 指向 `Supabase Auth` issuer base URL
- v1 只支持 `Authorization: Bearer <access_token>` 方式
- 当前部署利用 function 子路径暴露 protected resource metadata，并通过 `WWW-Authenticate` 显式告知客户端

## 4. 工具总览

v1 固定暴露以下 tools：

- `list_devices`
- `list_device_capabilities`
- `invoke_device_capability`
- `get_artifact`

v2 预留：

- `create_media_session`
- `get_media_session`
- `close_media_session`

v3 预留：

- `start_stream_capability`
- `stop_stream_capability`
- `confirm_risky_action`

## 5. 通用返回结构

所有 tool 调用统一外层 envelope：

```json
{
  "ok": true,
  "request_id": "req_123",
  "data": {},
  "error": null
}
```

失败时：

```json
{
  "ok": false,
  "request_id": "req_123",
  "data": null,
  "error": {
    "code": "device_offline",
    "message": "Target device is offline.",
    "details": {}
  }
}
```

## 6. Tool: `list_devices`

### 6.1 目的

返回当前 OAuth 身份对应 `user_id` 下可见设备及其最新摘要。

### 6.2 输入

```json
{
  "include_offline": false
}
```

### 6.3 输出

```json
{
  "devices": [
    {
      "device_id": "dev_123",
      "name": "Pixel 9 Pro",
      "platform": "android",
      "status": "active",
      "online": true,
      "last_seen_at": "2026-03-10T07:00:00Z",
      "permission_summary": {
        "camera": "granted",
        "contacts": "granted",
        "screen_capture": "granted"
      },
      "blocked_capabilities": []
    }
  ]
}
```

### 6.4 规则

- 只返回当前 `user_id` 下设备
- 设备摘要来自最新 snapshot
- 不在这里返回完整 capability 列表

## 7. Tool: `list_device_capabilities`

### 7.1 目的

返回单台设备的 capability 目录和当前 availability。

### 7.2 输入

```json
{
  "device_id": "dev_123"
}
```

### 7.3 输出

```json
{
  "device_id": "dev_123",
  "capabilities": [
    {
      "capability_id": "cap_123",
      "capability_key": "vision.camera_capture",
      "category": "vision",
      "name": "camera_capture",
      "risk_level": "moderate",
      "availability": "available",
      "supports_stream": false,
      "input_schema": {
        "type": "object"
      },
      "output_schema": {
        "type": "object"
      },
      "artifact_types": ["image"],
      "unavailable_reason": null
    }
  ]
}
```

## 8. Tool: `invoke_device_capability`

### 8.1 目的

向某台设备发起一次 one-shot 能力调用，并返回结构化结果或 artifact 引用。

### 8.2 输入

```json
{
  "device_id": "dev_123",
  "capability": "vision.camera_capture",
  "input": {
    "camera": "main",
    "flash": false
  }
}
```

### 8.3 v1 行为

- 一次调用只针对一台设备
- 一次调用只执行一个 capability
- 内部通过 `device_job` 编排
- 不把长等待塞进单次函数生命周期
- 超时应返回稳定错误或 job 级状态

### 8.4 输出

```json
{
  "job_id": "job_123",
  "device_id": "dev_123",
  "capability": "vision.camera_capture",
  "status": "succeeded",
  "result_type": "artifact",
  "structured_result": null,
  "artifacts": [
    {
      "artifact_id": "art_123",
      "artifact_type": "image",
      "mime_type": "image/jpeg"
    }
  ],
  "summary": "Captured one photo."
}
```

## 9. Tool: `get_artifact`

### 9.1 目的

把 artifact 引用解析成 metadata 与短时 `signed_url`。

### 9.2 输入

```json
{
  "artifact_id": "art_123"
}
```

### 9.3 输出

```json
{
  "artifact_id": "art_123",
  "artifact_type": "image",
  "mime_type": "image/jpeg",
  "byte_size": 482193,
  "created_at": "2026-03-10T07:00:00Z",
  "access": {
    "type": "signed_url",
    "url": "https://...",
    "expires_at": "2026-03-10T07:05:00Z"
  },
  "metadata": {}
}
```

## 10. 常见错误码

最少固定以下错误：

- `auth_invalid`
- `auth_expired`
- `auth_forbidden`
- `device_not_found`
- `device_forbidden`
- `device_offline`
- `capability_unavailable`
- `permission_denied`
- `artifact_not_found`
- `artifact_forbidden`
- `artifact_expired`
- `internal_error`

## 11. v2 / v3 扩展约束

- v2 `media session` 控制面仍然挂在同一个 Edge-hosted MCP Gateway
- v2 媒体流仍然走 `WebRTC`
- v3 可以增加长生命周期 stream / action 能力，但不推翻 v1 的 envelope、作用域和 artifact 模型
