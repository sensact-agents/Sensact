# Sensact 系统架构设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-app-product-design.md](/Users/luolingfeng/Sensact/docs/sensact-app-product-design.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
  - [sensact-oauth-consent.md](/Users/luolingfeng/Sensact/docs/sensact-oauth-consent.md)
  - [sensact-artifact-access-policy.md](/Users/luolingfeng/Sensact/docs/sensact-artifact-access-policy.md)
  - [sensact-media-session-contract.md](/Users/luolingfeng/Sensact/docs/sensact-media-session-contract.md)

## 1. 目标

这份文档把 `Sensact` 落到系统架构层，回答四个问题：

1. `Sensact MCP Server` 部署在哪里
2. remote MCP 认证如何与 `Supabase Auth` 对齐
3. 设备、LLM、云端之间的发现和调用如何闭环
4. v1 到 v3 如何在同一套架构上渐进演进

本文采用当前固定方案：

- `Sensact MCP Server` 部署在 `Supabase Edge Functions`
- `Supabase Auth` 作为 `MCP OAuth / authorization server`
- 设备归属边界是 `user_id`
- 同一用户下所有已登录设备对该用户的 MCP 会话默认可见
- v1 正式能力只包含 `camera_capture`、`find_contact`、`screen_capture`
- v2 引入 `WebRTC` 实时音视频
- v3 引入高级 `action` 与实时 inference orchestration

## 2. 架构原则

- 单一身份源：所有用户、设备和 MCP 授权都以 `Supabase Auth` 为根
- 官方 remote MCP：客户端通过标准 MCP 授权流程连接服务器
- Edge-first：v1 MCP server 直接部署在 `Supabase Edge Functions`
- 控制与媒体分离：控制、发现、作业、结果读取走 `MCP`；实时媒体走 `WebRTC`
- 用户作用域优先：MCP 会话默认继承 `user_id` 下的设备可见范围
- 结果类型显式化：结构化小结果直返，媒体结果返回 artifact 引用
- 渐进增强：v1 先做稳定控制面，v2 再加实时媒体，v3 再加复杂动作与推理

## 3. 总体拓扑

```mermaid
flowchart LR
    subgraph Clients["Client Layer"]
        MCPCLIENT["Remote MCP Client\nCodex / Claude / Custom"]
        AND["Android Runtime"]
        IOS["iOS Runtime"]
        DESK["Desktop Runtime"]
    end

    subgraph Supabase["Supabase"]
        AUTH["Auth / OAuth Server"]
        EDGE["Edge Function MCP Gateway"]
        DB["Postgres + RLS"]
        RT["Realtime"]
        STO["Storage"]
    end

    subgraph Media["Media Plane"]
        SIG["Signaling State"]
        RTC["WebRTC Peer / SFU"]
    end

    MCPCLIENT --> AUTH
    MCPCLIENT --> EDGE
    EDGE --> AUTH
    EDGE --> DB
    EDGE --> RT
    EDGE --> STO
    AND --> AUTH
    IOS --> AUTH
    DESK --> AUTH
    AND --> DB
    IOS --> DB
    DESK --> DB
    AND --> RT
    IOS --> RT
    DESK --> RT
    AND --> STO
    IOS --> STO
    DESK --> STO
    EDGE -. v2+ .-> SIG
    AND -. v2+ .-> SIG
    IOS -. v2+ .-> SIG
    DESK -. v2+ .-> SIG
    SIG -. v2+ .-> RTC
```

## 4. 核心组件

### 4.1 Supabase Edge Function MCP Gateway

`Sensact MCP Server` 在 v1 的物理形态就是一个 `Supabase Edge Function MCP Gateway`，它负责：

- 暴露 remote MCP server URL
- 暴露 protected resource metadata URL
- 处理 MCP transport
- 从 OAuth identity 解析 `user_id`
- 建立 `MCP Session`
- 提供 `list_devices()`、`list_device_capabilities()`、`invoke_device_capability()`、`get_artifact()`
- 对能力调用做输入校验、风险校验、权限校验和审计记录
- 聚合作业状态和 artifact 访问结果，向客户端返回统一响应

它不负责：

- 在服务端执行设备能力
- 持久保存实时媒体流
- 替代 device runtime 的平台权限判断

### 4.2 Supabase Auth

`Supabase Auth` 在这套架构里不只是用户登录服务，同时也是：

- remote MCP 所需的 OAuth authorization server
- token / refresh token 的签发方
- user identity 的唯一来源
- device login 和 MCP login 的统一身份根

这意味着 `Sensact` 不需要再自建一套平行 auth 层。

当前固定入口：

- MCP server URL
  - `https://<project-ref>.supabase.co/functions/v1/mcp`
- protected resource metadata URL
  - `https://<project-ref>.supabase.co/functions/v1/mcp/.well-known/oauth-protected-resource`
- authorization server metadata URL
  - `https://<project-ref>.supabase.co/auth/v1/.well-known/oauth-authorization-server`

### 4.3 Device Runtime

设备侧运行时是每个平台上的本地代理，职责包括：

- 持有当前用户登录态
- 启动后完成设备注册和 capability sync
- 订阅属于自己的 job 流
- 执行本地能力并回写结果
- 上传 artifact
- 维持 heartbeat、在线状态和权限阻塞摘要

### 4.4 Supabase Data Plane

`Supabase` 的其他基础能力继续承担：

- `Postgres + RLS`
  - device、capability、snapshot、job、artifact、audit
- `Realtime`
  - job 分发
  - presence 与 v2 signaling state
- `Storage`
  - 照片、截图、录音等 private artifact

## 5. 认证与信任边界

### 5.1 统一身份模型

系统只承认三类核心身份：

- `User`
  - 来自 `Supabase Auth`
- `Device`
  - 属于某个 `user_id` 的注册设备
- `MCP Session`
  - 由 remote MCP OAuth identity 派生的调用会话

### 5.2 MCP 授权流程

v1 固定采用标准 remote MCP 授权模型：

1. 客户端添加 `Sensact MCP Server` URL
2. 若未带 token，MCP Gateway 返回 `401 + WWW-Authenticate`
3. 客户端通过 `resource_metadata` 发现 protected resource metadata
4. 客户端通过 `authorization_servers` 发现 `Supabase Auth` metadata
5. 用户在浏览器中完成 Supabase 登录与授权
6. 客户端拿到 access token / refresh token
7. 客户端携带 OAuth 身份访问 Edge-hosted MCP Gateway
8. Gateway 校验当前 identity，并将其映射为 `user_id`

这里不再引入：

- 直接手动注入 access token 作为主流程
- 自定义兼容 token 交换层
- 自建 API key 模型

实现约束：

- `mcp` Edge Function 必须关闭平台级 JWT pre-verification，让 gateway 自己发出 OAuth challenge
- 未认证访问必须返回 `WWW-Authenticate: Bearer ... resource_metadata="..."`
- `Supabase Auth` 继续负责 authorization、token、refresh 和 identity

### 5.3 授权边界

v1 授权规则固定如下：

- `list_devices()` 只能返回当前 `user_id` 下的设备
- `invoke_device_capability()` 只能调用当前 `user_id` 下的设备
- `get_artifact()` 只能读取当前 `user_id` 下的 artifact
- 设备只能消费分发给自己的 jobs
- 高风险 capability 即便同属一个用户，也必须支持额外确认机制

## 6. 数据域

建议固定以下数据域：

- `devices`
- `device_snapshots`
- `capabilities`
- `capability_availability`
- `device_jobs`
- `job_results`
- `artifacts`
- `artifact_access_logs`
- `audit_logs`
- `mcp_sessions`

这些域继续落在同一套 `Supabase` 数据平面中，不单独拆库。

## 7. 关键调用流

### 7.1 设备注册流

```mermaid
sequenceDiagram
    participant User
    participant Device
    participant Auth as Supabase Auth
    participant DB as Supabase DB

    User->>Device: Login with Supabase
    Device->>Auth: Get session
    Auth-->>Device: access token / refresh token
    Device->>DB: upsert device + capability + snapshot
    DB-->>Device: registered
```

### 7.2 MCP 授权与发现流

```mermaid
sequenceDiagram
    participant User
    participant Client as Remote MCP Client
    participant Auth as Supabase Auth
    participant MCP as Edge Function MCP Gateway
    participant DB as Supabase DB

    User->>Client: Add MCP server URL
    Client->>MCP: unauthenticated request
    MCP-->>Client: 401 + WWW-Authenticate(resource_metadata)
    Client->>MCP: read protected resource metadata
    Client->>Auth: OAuth discovery + authorization
    User->>Auth: Login / consent
    Auth-->>Client: access token / refresh token
    Client->>MCP: list_devices()
    MCP->>DB: query devices by user_id
    DB-->>MCP: devices
    MCP-->>Client: normalized response
```

### 7.3 能力调用流

```mermaid
sequenceDiagram
    participant Client as Remote MCP Client
    participant MCP as Edge Function MCP Gateway
    participant DB as Supabase DB
    participant RT as Supabase Realtime
    participant Device as Device Runtime

    Client->>MCP: invoke_device_capability(device_id, capability, input)
    MCP->>DB: verify device ownership
    MCP->>DB: create device_job
    MCP->>RT: publish job event
    RT-->>Device: job assigned
    Device->>Device: execute locally
    Device->>DB: write result + artifacts
    MCP->>DB: read final result
    MCP-->>Client: structured result or artifact refs
```

## 8. v2 / v3 演进

### 8.1 v2

- `create_media_session` / `get_media_session` / `close_media_session` 继续挂在同一个 Edge-hosted MCP Gateway
- signaling state 可继续存放在 `Supabase Realtime`
- `WebRTC` 只传真实媒体帧，不经过 Edge Function

### 8.2 v3

- 增加长生命周期 stream job
- 增加高级 action job
- 增加 inference orchestration 和更严格风险确认

如果 v2/v3 的 worker 编排明显变重，再考虑拆出独立服务；v1 不预设这一复杂度。

## 9. 系统约束

- Edge Function 只做 MCP control plane，不做媒体转发
- 不依赖内存态 session 作为唯一真相
- 所有可持久状态都回落到 `Supabase`
- 不允许跨用户设备访问
- artifact 只通过 private storage + `signed_url` 读取

## 10. 近期实施优先级

1. 把文档、schema 和代码骨架统一成 `Supabase OAuth remote MCP` 叙事
2. 先实现 Edge Function MCP Gateway 的 discovery 与 one-shot execution path
3. 再落 Android runtime 的设备注册、job 消费和 artifact 上传闭环
