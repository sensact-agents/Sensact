# Sensact 数据模型设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-app-product-design.md](/Users/luolingfeng/Sensact/docs/sensact-app-product-design.md)
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)

## 1. 目标

这份文档把系统架构里的数据域落成一套可实现的数据模型约束，重点回答：

1. 核心对象有哪些，彼此怎么关联
2. 哪些字段和状态必须从 v1 就固定
3. `Supabase Auth`、RLS 和服务端聚合如何协同
4. v2/v3 如何在不推翻 v1 的前提下扩展

本文不追求写死所有 SQL DDL，而是先固定实体边界、关键字段、索引方向和访问规则。

## 2. 设计原则

- 所有业务数据以 `user_id` 为顶层归属边界
- 所有可发现对象都必须可追溯到 `device_id`
- 作业与结果分离，避免一张表同时承载 command、status、payload、artifact
- capability 是设备自声明模型，availability 是运行时状态，不与 capability 定义混写
- snapshot 是当前态，event 是历史态，两者不能混淆
- artifact 元数据与对象存储路径分离
- 能在 v1 用 one-shot 跑通，但字段预留 streaming / session 模式

## 3. 数据域总览

```mermaid
erDiagram
    users ||--o{ devices : owns
    users ||--o{ mcp_sessions : opens
    devices ||--o{ device_snapshots : reports
    devices ||--o{ device_presence : emits
    devices ||--o{ capabilities : exposes
    devices ||--o{ device_jobs : executes
    device_jobs ||--o{ job_attempts : retries
    device_jobs ||--o{ job_events : emits
    device_jobs ||--o| job_results : yields
    job_results ||--o{ artifacts : references
    users ||--o{ artifacts : owns
    users ||--o{ audit_logs : generates
```

数据域分成六组：

- `Identity`
- `Device Registry`
- `Capability`
- `Execution`
- `Artifact`
- `Governance`

## 4. Identity 域

### 4.1 `users`

来源是 `Supabase Auth`，业务侧一般不自己维护主用户表，只需要引用 `auth.users.id`。

业务侧需要一张轻量 profile 投影时，可定义：

- `user_id`
- `display_name`
- `created_at`
- `updated_at`

v1 不需要复杂 profile 字段，避免重复建设身份源。

### 4.2 `user_sessions`

可选表，用于记录设备端或客户端的业务会话痕迹：

- `id`
- `user_id`
- `session_type`
  - `device`
  - `llm_client`
- `client_name`
- `last_seen_at`
- `expires_at`
- `metadata`

如果 v1 不需要持久化所有 session，可先不物化这张表，但 `mcp_sessions` 需要独立保留。

### 4.3 `mcp_sessions`

用于审计和调试 LLM 侧会话：

- `id`
- `user_id`
- `client_name`
- `auth_mode`
  - `supabase_jwt`
  - `mcp_access_token`
  - `supabase_oauth_remote_mcp`
- `opened_at`
- `last_seen_at`
- `closed_at`
- `status`
- `metadata`

这张表不承载授权策略，只负责追踪会话上下文。

## 5. Device Registry 域

### 5.1 `devices`

这是核心主表。建议字段：

- `id`
- `user_id`
- `platform`
  - `android`
  - `ios`
  - `desktop`
- `platform_version`
- `app_version`
- `device_name`
- `device_model`
- `runtime_version`
- `status`
  - `active`
  - `offline`
  - `revoked`
- `registered_at`
- `last_seen_at`
- `metadata`

约束：

- `user_id` 非空
- `platform` 非空
- 每条 device 记录只属于一个 `user_id`

索引建议：

- `(user_id, last_seen_at desc)`
- `(user_id, status)`

### 5.2 `device_snapshots`

存放设备当前摘要，供 `list_devices()` 直接读取：

- `id`
- `device_id`
- `user_id`
- `online`
- `battery_level`
- `network_type`
- `permission_summary`
- `blocked_capabilities`
- `current_runtime_state`
- `captured_at`

建议只保留最近快照或采用 append-only + materialized latest view。

### 5.3 `device_presence`

用于记录在线事件流：

- `id`
- `device_id`
- `user_id`
- `presence_type`
  - `online`
  - `heartbeat`
  - `offline`
- `payload`
- `created_at`

v1 的发现接口不应直接扫这张表，而应读 `device_snapshots` 或 latest view。

### 5.4 `device_permissions`

用于拆出权限层，避免 snapshot 结构无限膨胀：

- `id`
- `device_id`
- `user_id`
- `permission_name`
  - `camera`
  - `contacts`
  - `screen_capture`
  - `microphone`
- `status`
  - `granted`
  - `denied`
  - `restricted`
  - `unknown`
- `updated_at`
- `reason`

## 6. Capability 域

### 6.1 `capabilities`

每条记录代表某个 device 上的一种能力：

- `id`
- `device_id`
- `user_id`
- `capability_key`
  - 例如 `vision.camera_capture`
- `category`
  - `vision`
  - `voice`
  - `contacts`
  - `device`
  - `action`
- `name`
- `version`
- `risk_level`
- `input_schema`
- `output_schema`
- `artifact_types`
- `supports_stream`
- `declared_at`
- `updated_at`

约束：

- `(device_id, capability_key)` 唯一
- `user_id` 与 device owner 一致

### 6.2 `capability_availability`

单独存 runtime availability，避免频繁改写 capability 定义：

- `id`
- `capability_id`
- `device_id`
- `user_id`
- `availability`
  - `available`
  - `blocked`
  - `unavailable`
- `unavailable_reason`
- `updated_at`

这样 `list_device_capabilities()` 可以 join capability 定义和 availability 当前态。

### 6.3 `capability_versions`

可选扩展表，用于记录 handler 或协议升级：

- `id`
- `capability_id`
- `runtime_version`
- `schema_version`
- `created_at`

v1 可以不实现，但文档上先留边界。

## 7. Execution 域

### 7.1 `device_jobs`

系统的 command 主表。建议字段：

- `id`
- `user_id`
- `device_id`
- `capability_id`
- `capability_key`
- `mode`
  - `request`
  - `session`
  - `stream`
- `status`
  - `queued`
  - `dispatched`
  - `running`
  - `succeeded`
  - `failed`
  - `cancelled`
- `requested_by_session_id`
- `input_payload`
- `priority`
- `created_at`
- `started_at`
- `completed_at`
- `timeout_at`

v1 只启用 `mode = request`，但字段先按统一模型保留。

索引建议：

- `(device_id, status, created_at desc)`
- `(user_id, created_at desc)`
- `(requested_by_session_id, created_at desc)`

### 7.2 `job_attempts`

用于记录重试和设备侧消费尝试：

- `id`
- `job_id`
- `device_id`
- `attempt_no`
- `started_at`
- `finished_at`
- `status`
- `error_code`
- `error_message`

这张表是定位 delivery 与 execution 问题的关键。

### 7.3 `job_events`

用于记录过程事件：

- `id`
- `job_id`
- `device_id`
- `event_type`
  - `queued`
  - `delivered`
  - `permission_blocked`
  - `upload_started`
  - `upload_completed`
  - `completed`
  - `failed`
- `payload`
- `created_at`

v2/v3 的 streaming status 也走这张表。

### 7.4 `job_results`

用于存最终归一化结果：

- `id`
- `job_id`
- `device_id`
- `user_id`
- `result_type`
  - `structured`
  - `artifact`
  - `mixed`
- `structured_payload`
- `summary_text`
- `completed_at`

规则：

- 一条 job 最多对应一条当前 final result
- 多文件产物通过 artifact 关联表达，不直接塞数组 URL

## 8. Artifact 域

### 8.1 `artifacts`

artifact 主表建议字段：

- `id`
- `user_id`
- `device_id`
- `job_id`
- `artifact_type`
  - `image`
  - `audio`
  - `video`
  - `json`
- `storage_bucket`
- `storage_path`
- `mime_type`
- `byte_size`
- `checksum`
- `created_at`
- `expires_at`
- `metadata`

约束：

- artifact 元数据必须存在于 DB
- 对象内容必须存在于 Storage
- 两者通过 `storage_bucket + storage_path` 关联

### 8.2 `artifact_variants`

用于缩略图、转码版本、低清版本：

- `id`
- `artifact_id`
- `variant_type`
- `storage_path`
- `mime_type`
- `metadata`

v1 可以不实现，但截图和照片后续很容易需要 thumbnail。

### 8.3 `artifact_access_logs`

用于审计敏感媒体访问：

- `id`
- `artifact_id`
- `user_id`
- `session_id`
- `access_type`
  - `signed_url_issued`
  - `downloaded`
- `created_at`

## 9. Governance 域

### 9.1 `audit_logs`

记录所有关键控制动作：

- `id`
- `user_id`
- `device_id`
- `session_id`
- `action_type`
- `target_type`
- `target_id`
- `result`
- `metadata`
- `created_at`

### 9.2 `policy_decisions`

为 v3 预留更细粒度策略判断：

- `id`
- `user_id`
- `device_id`
- `capability_id`
- `decision`
- `reason`
- `created_at`

### 9.3 `risk_prompts`

记录高风险确认：

- `id`
- `job_id`
- `prompt_type`
- `status`
- `resolved_at`

v1 可不物化，v3 再启用。

## 10. 关系与删除策略

删除规则建议：

- 删除用户时，级联清理 devices、jobs、artifacts 元数据
- 删除 device 时，不直接物理删除历史 jobs 和 audit，改为 `status = revoked`
- artifact 对象删除前，必须先删除或标记 DB 元数据

归档规则建议：

- `devices`
  - 软删除
- `device_jobs`
  - 长期保留摘要
- `job_events`
  - 可按时间归档
- `artifacts`
  - 根据存储策略 TTL 清理

## 11. RLS 与访问控制

### 11.1 用户侧

所有用户可直接访问的表都应满足：

- `user_id = auth.uid()`

适用对象：

- `devices`
- `device_snapshots`
- `capabilities`
- `capability_availability`
- `device_jobs`
- `job_results`
- `artifacts`

### 11.2 设备侧

设备运行时通常不适合拥有广泛表级写权限，建议通过服务端或受控策略只允许：

- 更新自己对应的 device 记录
- 上报 snapshot、presence
- 写回分配给自己的 jobs 的 result 与 events

如果设备直接使用用户 token，则必须在服务层追加 `device_id` 校验，不能只依赖用户态 RLS。

### 11.3 MCP Service

`MCP Service` 使用服务角色访问数据库，但每个查询都必须显式带 `user_id` 过滤。

服务端禁止：

- 无条件扫全表找 device
- 仅凭 `device_id` 读取而不校验其 `user_id`
- 给 artifact 签发不绑定用户上下文的长期公开 URL

## 12. 状态机

### 12.1 Device 状态

`devices.status`：

- `active`
- `offline`
- `revoked`

`device_snapshots.online`：

- `true`
- `false`

两者关系：

- `status` 代表管理态
- `online` 代表运行态

### 12.2 Job 状态

`device_jobs.status` 状态流：

`queued -> dispatched -> running -> succeeded`

失败分支：

- `queued -> failed`
- `dispatched -> failed`
- `running -> failed`
- 任意阶段 -> `cancelled`

### 12.3 Availability 状态

`capability_availability.availability`：

- `available`
- `blocked`
- `unavailable`

其中：

- `blocked`
  - 通常是权限或前置条件问题
- `unavailable`
  - 通常是平台或运行时不支持

## 13. v1 到 v3 的演进策略

### 13.1 v1

必须先稳定：

- `devices`
- `device_snapshots`
- `capabilities`
- `capability_availability`
- `device_jobs`
- `job_results`
- `artifacts`
- `audit_logs`

### 13.2 v2

新增但不推翻：

- `media_sessions`
- `media_session_participants`
- `stream-oriented job_events`

### 13.3 v3

新增：

- `policy_decisions`
- `risk_prompts`
- 更复杂的 `stream/session` job 生命周期

## 14. 推荐落地顺序

1. 先固定主键、外键和 `user_id` 归属规则
2. 实现 `devices`、`capabilities`、`device_jobs`、`artifacts` 四条主线
3. 给 `list_devices()` 和 `list_device_capabilities()` 准备稳定读取模型
4. 给 `invoke_device_capability()` 准备稳定写模型
5. 最后再加优化表、版本表、策略表

## 15. 结论

`Sensact` 的数据模型应该优先服务于三个稳定目标：

- 当前用户能稳定发现自己的设备
- LLM 能稳定向设备发起 one-shot job 并拿到结果
- 未来可以在不推翻 v1 的前提下扩展到实时媒体和高级动作

所以 v1 的核心不是把表做多，而是把边界做对：`user_id` 归属、device/capability/job/artifact 分层、snapshot 与 event 分离、result 与 artifact 分离。
