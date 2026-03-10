# Sensact Supabase Schema / Migration Spec

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-data-model.md](/Users/luolingfeng/Sensact/docs/sensact-data-model.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)

## 1. 目标

这份文档把数据模型进一步收敛成可迁移的 `Supabase Postgres` schema 规格，目标是：

- 给 v1 的数据库迁移提供明确的表边界
- 固定主键、外键、索引和 RLS 策略方向
- 保证 `MCP Service`、`Device Runtime`、artifact 存储可以共享同一套数据基础

## 2. Schema 规划

建议拆成逻辑 schema：

- `public`
  - 核心业务表，供 `Supabase` 客户端和服务端使用
- `storage`
  - 继续使用 `Supabase Storage`
- `auth`
  - 直接使用 `Supabase Auth`

v1 不建议额外引入过多自定义 schema，先保持部署简单。

## 3. 迁移顺序

推荐按以下批次创建：

1. Device Registry
2. Capability
3. Execution
4. Artifact
5. Governance
6. RLS + indexes + triggers

## 4. Device Registry 表

### 4.1 `public.devices`

建议字段：

```sql
id uuid primary key default gen_random_uuid()
user_id uuid not null references auth.users(id) on delete cascade
platform text not null check (platform in ('android', 'ios', 'desktop'))
platform_version text
app_version text
device_name text not null
device_model text
runtime_version text
status text not null default 'active' check (status in ('active', 'offline', 'revoked'))
registered_at timestamptz not null default now()
last_seen_at timestamptz
metadata jsonb not null default '{}'::jsonb
```

索引：

```sql
create index idx_devices_user_last_seen on public.devices (user_id, last_seen_at desc);
create index idx_devices_user_status on public.devices (user_id, status);
```

### 4.2 `public.device_snapshots`

```sql
id uuid primary key default gen_random_uuid()
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
online boolean not null default false
battery_level integer
network_type text
permission_summary jsonb not null default '{}'::jsonb
blocked_capabilities text[] not null default '{}'
current_runtime_state text
captured_at timestamptz not null default now()
```

索引：

```sql
create index idx_device_snapshots_device_captured on public.device_snapshots (device_id, captured_at desc);
create index idx_device_snapshots_user_captured on public.device_snapshots (user_id, captured_at desc);
```

### 4.3 `public.device_presence`

```sql
id uuid primary key default gen_random_uuid()
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
presence_type text not null check (presence_type in ('online', 'heartbeat', 'offline'))
payload jsonb not null default '{}'::jsonb
created_at timestamptz not null default now()
```

### 4.4 `public.device_permissions`

```sql
id uuid primary key default gen_random_uuid()
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
permission_name text not null
status text not null check (status in ('granted', 'denied', 'restricted', 'unknown'))
reason text
updated_at timestamptz not null default now()
```

约束：

```sql
create unique index idx_device_permissions_unique on public.device_permissions (device_id, permission_name);
```

## 5. Capability 表

### 5.1 `public.capabilities`

```sql
id uuid primary key default gen_random_uuid()
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
capability_key text not null
category text not null check (category in ('vision', 'voice', 'contacts', 'device', 'action'))
name text not null
version text not null
risk_level text not null check (risk_level in ('low', 'moderate', 'high'))
input_schema jsonb not null
output_schema jsonb not null
artifact_types text[] not null default '{}'
supports_stream boolean not null default false
declared_at timestamptz not null default now()
updated_at timestamptz not null default now()
```

约束：

```sql
create unique index idx_capabilities_device_key on public.capabilities (device_id, capability_key);
create index idx_capabilities_user_category on public.capabilities (user_id, category);
```

### 5.2 `public.capability_availability`

```sql
id uuid primary key default gen_random_uuid()
capability_id uuid not null references public.capabilities(id) on delete cascade
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
availability text not null check (availability in ('available', 'blocked', 'unavailable'))
unavailable_reason text
updated_at timestamptz not null default now()
```

约束：

```sql
create unique index idx_capability_availability_unique on public.capability_availability (capability_id);
create index idx_capability_availability_device on public.capability_availability (device_id, availability);
```

## 6. Execution 表

### 6.1 `public.mcp_sessions`

```sql
id uuid primary key default gen_random_uuid()
user_id uuid not null references auth.users(id) on delete cascade
client_name text
auth_mode text not null check (auth_mode in ('supabase_jwt', 'mcp_access_token'))
opened_at timestamptz not null default now()
last_seen_at timestamptz not null default now()
closed_at timestamptz
status text not null default 'open' check (status in ('open', 'closed', 'expired'))
metadata jsonb not null default '{}'::jsonb
```

v1 当前推荐新增：

```sql
alter table public.mcp_sessions
  add constraint mcp_sessions_auth_mode_check
  check (auth_mode in ('supabase_jwt', 'mcp_access_token', 'supabase_oauth_remote_mcp'))
```

### 6.2 `public.device_jobs`

```sql
id uuid primary key default gen_random_uuid()
user_id uuid not null references auth.users(id) on delete cascade
device_id uuid not null references public.devices(id) on delete restrict
capability_id uuid references public.capabilities(id) on delete set null
capability_key text not null
mode text not null default 'request' check (mode in ('request', 'session', 'stream'))
status text not null default 'queued' check (status in ('queued', 'dispatched', 'running', 'succeeded', 'failed', 'cancelled'))
requested_by_session_id uuid references public.mcp_sessions(id) on delete set null
input_payload jsonb not null default '{}'::jsonb
priority integer not null default 3
created_at timestamptz not null default now()
started_at timestamptz
completed_at timestamptz
timeout_at timestamptz
```

索引：

```sql
create index idx_device_jobs_device_status_created on public.device_jobs (device_id, status, created_at desc);
create index idx_device_jobs_user_created on public.device_jobs (user_id, created_at desc);
create index idx_device_jobs_session_created on public.device_jobs (requested_by_session_id, created_at desc);
```

### 6.3 `public.job_attempts`

```sql
id uuid primary key default gen_random_uuid()
job_id uuid not null references public.device_jobs(id) on delete cascade
device_id uuid not null references public.devices(id) on delete cascade
attempt_no integer not null
started_at timestamptz not null default now()
finished_at timestamptz
status text not null check (status in ('running', 'succeeded', 'failed'))
error_code text
error_message text
```

### 6.4 `public.job_events`

```sql
id uuid primary key default gen_random_uuid()
job_id uuid not null references public.device_jobs(id) on delete cascade
device_id uuid not null references public.devices(id) on delete cascade
event_type text not null
payload jsonb not null default '{}'::jsonb
created_at timestamptz not null default now()
```

### 6.5 `public.job_results`

```sql
id uuid primary key default gen_random_uuid()
job_id uuid not null references public.device_jobs(id) on delete cascade
device_id uuid not null references public.devices(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
result_type text not null check (result_type in ('structured', 'artifact', 'mixed'))
structured_payload jsonb
summary_text text
completed_at timestamptz not null default now()
```

约束：

```sql
create unique index idx_job_results_job_unique on public.job_results (job_id);
```

## 7. Artifact 表

### 7.1 `public.artifacts`

```sql
id uuid primary key default gen_random_uuid()
user_id uuid not null references auth.users(id) on delete cascade
device_id uuid references public.devices(id) on delete set null
job_id uuid references public.device_jobs(id) on delete set null
artifact_type text not null check (artifact_type in ('image', 'audio', 'video', 'json'))
storage_bucket text not null
storage_path text not null
mime_type text not null
byte_size bigint
checksum text
created_at timestamptz not null default now()
expires_at timestamptz
metadata jsonb not null default '{}'::jsonb
```

约束：

```sql
create unique index idx_artifacts_bucket_path_unique on public.artifacts (storage_bucket, storage_path);
create index idx_artifacts_user_created on public.artifacts (user_id, created_at desc);
create index idx_artifacts_job on public.artifacts (job_id);
```

### 7.2 `public.artifact_access_logs`

```sql
id uuid primary key default gen_random_uuid()
artifact_id uuid not null references public.artifacts(id) on delete cascade
user_id uuid not null references auth.users(id) on delete cascade
session_id uuid references public.mcp_sessions(id) on delete set null
access_type text not null check (access_type in ('signed_url_issued', 'downloaded'))
created_at timestamptz not null default now()
```

## 8. Governance 表

### 8.1 `public.audit_logs`

```sql
id uuid primary key default gen_random_uuid()
user_id uuid not null references auth.users(id) on delete cascade
device_id uuid references public.devices(id) on delete set null
session_id uuid references public.mcp_sessions(id) on delete set null
action_type text not null
target_type text not null
target_id uuid
result text not null
metadata jsonb not null default '{}'::jsonb
created_at timestamptz not null default now()
```

### 8.2 v3 预留

以下表先不进 v1 migration，但预留设计位：

- `policy_decisions`
- `risk_prompts`
- `media_sessions`
- `media_session_participants`

## 9. 视图与辅助对象

### 9.1 `public.device_latest_snapshots`

建议建一个只读视图或 materialized view：

- 每台 device 只返回最新 snapshot
- 用于 `list_devices()` 聚合读取

### 9.2 `public.device_capability_inventory`

建议建聚合视图：

- capability 定义
- availability 当前态
- 权限摘要

用于 `list_device_capabilities()` 简化查询逻辑。

## 10. 触发器与函数

建议从 v1 开始准备以下函数：

- `set_updated_at()`
  - 自动更新 `updated_at`
- `touch_device_last_seen(device_id)`
  - heartbeat 时更新 device 主表
- `assert_user_matches_device_owner(device_id, user_id)`
  - 服务层或数据库层做一致性校验

不建议把复杂业务流程写进数据库触发器。核心 orchestration 仍应放在 `MCP Service`。

## 11. RLS 策略方向

### 11.1 用户可读写

用户自己可读：

- `devices`
- `device_snapshots`
- `capabilities`
- `capability_availability`
- `device_jobs`
- `job_results`
- `artifacts`
- `artifact_access_logs`
- `audit_logs`

条件统一为：

```sql
user_id = auth.uid()
```

### 11.2 设备写回

如果设备端直接使用用户 token，则还需要服务层额外校验：

- 当前设备实例只能更新自己的 `device_id`
- 不能更新同用户下其他 device 的 snapshot / result

### 11.3 服务角色

`MCP Service` 使用 service role，但必须在应用层显式过滤：

- `where user_id = current_user`

禁止出现：

- 只靠 `device_id` 读写、不校验 `user_id`
- 给 artifact 返回长期公开链接

## 12. Storage 约定

建议 bucket 拆分：

- `sensact-images`
- `sensact-audio`
- `sensact-video`

路径约定：

```text
{user_id}/{device_id}/{job_id}/{artifact_id}
```

好处：

- 便于审计
- 便于按用户清理
- 便于和 DB 元数据对齐

## 13. 迁移文件建议

建议拆成：

1. `001_create_devices.sql`
2. `002_create_capabilities.sql`
3. `003_create_mcp_sessions_and_jobs.sql`
4. `004_create_artifacts_and_audit.sql`
5. `005_create_views_and_indexes.sql`
6. `006_enable_rls.sql`

## 14. v1 必须冻结的东西

在真正写 migration 之前，先冻结：

- 所有主表名
- `user_id` 归属策略
- `device_jobs.status` 枚举
- `capability.category` 枚举
- `artifact_type` 枚举
- Storage bucket 和 path 规则

## 15. 结论

v1 的 schema 重点不是追求一次性把所有未来能力都建完，而是先把最难改的边界冻结：

- `user_id` 顶层归属
- device / capability / job / artifact 分层
- snapshot / event / result 分离
- RLS 与 service role 的职责边界

只要这几件事先固定，v2 的 `WebRTC` 和 v3 的 `action`/stream 扩展都可以在这套 schema 之上继续演进。
