# Sensact MCP Gateway 内部设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
  - [sensact-oauth-consent.md](/Users/luolingfeng/Sensact/docs/sensact-oauth-consent.md)
  - [sensact-supabase-schema.md](/Users/luolingfeng/Sensact/docs/sensact-supabase-schema.md)
  - [sensact-artifact-access-policy.md](/Users/luolingfeng/Sensact/docs/sensact-artifact-access-policy.md)
  - [sensact-media-session-contract.md](/Users/luolingfeng/Sensact/docs/sensact-media-session-contract.md)

## 1. 目标

这份文档定义 `Sensact MCP Server` 作为 `Supabase Edge Function MCP Gateway` 的内部模块边界和请求生命周期，重点是：

- remote MCP 请求进入后如何解析 OAuth identity、鉴权、路由和审计
- `list_devices`、`list_device_capabilities`、`invoke_device_capability`、`get_artifact` 内部如何实现
- 如何在 Edge Function 约束下把 `Supabase`、job orchestration 和 artifact access 串成稳定控制面

## 2. 运行形态

v1 物理部署形态固定为：

- 一个主要 `Supabase Edge Function`
- 对外扮演 `Sensact MCP Server`
- 无内存级长生命周期状态依赖
- 所有持久状态都落回 `Supabase`

这意味着：

- 不依赖单实例内存缓存作为授权真相
- 不在 Edge Function 内保存长生命周期 job 状态
- 不在 Edge Function 内处理真实媒体帧
- function deployment 必须关闭平台级 JWT pre-verification

## 3. 网关职责

`Edge Function MCP Gateway` 负责：

- 处理 MCP transport
- 对未认证请求返回 `401 + WWW-Authenticate`
- 暴露 protected resource metadata
- 读取并验证当前 OAuth identity
- 建立 `MCP Session`
- 基于 `user_id` 聚合设备与能力数据
- 创建和追踪 `device_jobs`
- 归一化执行结果
- 为 artifact 生成受控访问引用
- 记录审计与观测事件

它不负责：

- 在服务端执行设备能力
- 长期保存实时媒体流
- 替代 device runtime 的平台权限判断

## 4. 内部模块

建议内部拆分为六个逻辑模块：

- `Transport Layer`
  - MCP transport adapter
  - request / response normalization
  - protected resource metadata route
  - `WWW-Authenticate` challenge builder
- `OAuth Context Adapter`
  - 从请求上下文解析 Supabase OAuth identity
- `Session Service`
  - `mcp_sessions` 生命周期
- `Discovery Service`
  - devices、snapshots、capabilities 查询
- `Execution Service`
  - job 创建、状态追踪、结果归并
- `Artifact Access Service`
  - artifact metadata 查询与短时 URL 签发

审计和 metrics 作为横切层附着在上述模块上。

## 5. 请求生命周期

```mermaid
flowchart TD
    A[Incoming MCP request] --> B[Transport Layer]
    B --> C[OAuth Context Adapter]
    C --> D[User Context]
    D --> E[Session Service]
    E --> F[Tool Router]
    F --> G[Discovery / Execution / Artifact Service]
    G --> H[Supabase DB / Realtime / Storage]
    H --> I[Normalize response]
    I --> J[Audit + Metrics]
    J --> K[Return MCP response]
```

## 6. OAuth Context Adapter

输入：

- remote MCP 客户端经标准 OAuth 流程获得的访问上下文

输出统一的 user context：

```json
{
  "user_id": "uuid",
  "auth_mode": "supabase_oauth_remote_mcp",
  "client_name": "codex",
  "request_id": "req_123"
}
```

失败时统一抛出：

- `auth_invalid`
- `auth_expired`
- `auth_forbidden`

前置发现行为：

- 若请求未带 token，gateway 不直接依赖平台 401
- gateway 自己返回 `401`，并附带 `resource_metadata` URL
- protected resource metadata 中的 `authorization_servers` 指向 `https://<project-ref>.supabase.co/auth/v1`

## 7. Session Service

职责：

- 找到或创建 `mcp_sessions`
- 更新 `last_seen_at`
- 记录 `client_name`
- 在请求链路里挂载 `session_id`

规则：

- `MCP Session` 不承载授权策略
- 只承载审计与调用上下文

## 8. Tool Router

建议显式注册每个 tool handler：

- `ListDevicesHandler`
- `ListDeviceCapabilitiesHandler`
- `InvokeDeviceCapabilityHandler`
- `GetArtifactHandler`
- v2 再加 `CreateMediaSessionHandler`

每个 handler 都应实现统一接口：

```ts
interface ToolHandler<I, O> {
  toolName: string
  execute(ctx: RequestContext, input: I): Promise<O>
}
```

## 9. Discovery Service

### 9.1 `list_devices`

内部步骤：

1. 从 `RequestContext` 取 `user_id`
2. 查询 `devices` + latest snapshot
3. 归一化 permission summary 和 blocked capabilities
4. 输出设备摘要列表

### 9.2 `list_device_capabilities`

内部步骤：

1. 校验 device 属于当前 `user_id`
2. 查询 `capabilities`
3. join `capability_availability`
4. 归一化 risk、availability、schema、artifact types

## 10. Execution Service

### 10.1 目标

把一次 `invoke_device_capability` 调用转换成可审计、可追踪、可重试的 `device_job`。

### 10.2 内部步骤

```mermaid
sequenceDiagram
    participant Gateway as MCP Gateway
    participant DB as Supabase DB
    participant RT as Realtime
    participant Device as Device Runtime

    Gateway->>DB: verify device ownership
    Gateway->>DB: verify capability + availability
    Gateway->>DB: create device_job
    Gateway->>RT: publish job event
    RT-->>Device: deliver job
    Device-->>DB: write result / artifacts
    Gateway->>DB: load final result
```

### 10.3 Edge 约束

v1 虽然对客户端暴露的是“一次调用拿一次结果”，内部仍然必须接受：

- create job
- short wait for result
- timeout

而不是把长时间等待做成单次 Edge Function 主流程。

## 11. Artifact Access Service

职责：

- 查询 `artifacts`
- 校验 artifact 属于当前 `user_id`
- 生成短时 `signed_url`
- 记录 `artifact_access_logs`

安全要求：

- 不返回永久公开 URL
- 不允许跨用户 artifact 读取
- 过期 artifact 返回稳定错误码

## 12. v2 媒体扩展

v2 继续沿用同一个 Edge-hosted MCP Gateway：

- `create_media_session`
- `get_media_session`
- `close_media_session`

扩展原则：

- Gateway 只负责会话控制
- signaling state 可以留在 `Supabase Realtime`
- `WebRTC` 只负责真实媒体帧

## 13. 观测与审计

每个 tool 至少记录：

- `user_id`
- `session_id`
- `action_type`
- `target_type`
- `target_id`
- `result`
- `latency_ms`

至少记录的指标：

- auth success / failure
- tool latency
- db query latency
- job dispatch success / failure
- artifact signed URL issuance

## 14. 近期实现优先级

1. 先实现 Gateway transport + OAuth context + discovery path
2. 再实现 one-shot execution path
3. 再实现 artifact access path
4. 最后再加 v2 media session 控制面
