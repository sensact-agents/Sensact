# Sensact Artifact 访问策略

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
  - [sensact-supabase-schema.md](/Users/luolingfeng/Sensact/docs/sensact-supabase-schema.md)

## 1. 目标

这份文档把 `artifact` 的访问控制、签名 URL、生命周期和审计规则单独固定下来，避免后续在 `Storage`、`MCP Service` 和 device runtime 之间出现不一致实现。

本文回答四个问题：

1. 谁可以读取 artifact
2. artifact 如何通过短时签名 URL 暴露给 LLM
3. artifact 何时失效或被回收
4. 哪些访问必须被审计

## 2. 基本原则

- 默认私有：所有 artifact 默认私有，不允许 public bucket
- 用户作用域：artifact 只属于一个 `user_id`
- 短时访问：LLM 读取 artifact 只能拿到短时 `signed_url`
- 元数据分离：元数据在 Postgres，二进制对象在 `Storage`
- 服务端签发：只有 `Sensact MCP Service` 或受控 server-side component 可以签发读取 URL
- 可追踪：每次签发和访问都要留下审计记录

## 3. 核心对象

### 3.1 Artifact 元数据

每个 artifact 至少包含：

- `artifact_id`
- `user_id`
- `device_id`
- `job_id`
- `artifact_type`
- `mime_type`
- `storage_bucket`
- `storage_path`
- `byte_size`
- `checksum`
- `created_at`
- `expires_at`
- `retention_class`
- `deleted_at`

### 3.2 Access Descriptor

`get_artifact()` 不直接返回 blob，而是返回一个 access descriptor：

```json
{
  "type": "signed_url",
  "url": "https://...signed...",
  "expires_at": "2026-03-10T09:05:00Z"
}
```

v1 只允许 `type = signed_url`。

### 3.3 Retention Class

建议固定三档：

- `ephemeral`
  - 临时结果，默认保留 24 小时到 7 天
- `standard`
  - 常规任务结果，默认保留 30 天
- `pinned`
  - 用户显式保留，直到用户删除

## 4. 所有权与授权

### 4.1 所有权规则

- artifact 创建时必须写入 `user_id`
- `device_id` 和 `job_id` 只能指向同一 `user_id` 下的记录
- 不允许跨用户挂接 artifact

### 4.2 读取规则

`get_artifact(artifact_id)` 必须同时满足：

1. 调用者已通过 `Supabase Auth` 或兼容 token 解析出 `user_id`
2. artifact 存在且未软删除
3. artifact 的 `user_id` 与当前会话一致
4. artifact 未过期，或者仍在允许的 grace window 内

否则返回稳定错误：

- `artifact_not_found`
- `artifact_forbidden`
- `artifact_expired`

### 4.3 设备写入规则

device runtime 只能写入：

- 自己执行的 `job_id`
- 自己所属 `device_id`
- 当前登录 `user_id` 范围内的 artifact metadata 和对象

设备不直接签发读取链接。

## 5. 存储布局

建议 bucket 固定为：

- `sensact-artifacts-private`

建议 path 规则：

```text
users/{user_id}/devices/{device_id}/jobs/{job_id}/{artifact_id}
```

优点：

- 路径天然带上用户作用域
- 方便做批量清理和按设备排查
- 审计时可以从 path 快速反推 owner

## 6. 签名 URL 策略

### 6.1 签发入口

签发只能发生在：

- `Sensact MCP Service` 内的 `Artifact Access Service`
- 受控的服务端函数，不允许客户端直签

### 6.2 TTL 规则

v1 建议：

- 默认 TTL: 5 分钟
- 最长 TTL: 15 分钟
- 返回给 LLM 的 `expires_at` 必须与实际签名过期时间一致

### 6.3 缓存与重签

- 同一 `artifact_id` 可以重复请求新的 `signed_url`
- 不保证多次请求 URL 相同
- 每次重签都必须更新审计记录

### 6.4 输出约束

`get_artifact()` 返回体至少包含：

- `artifact_id`
- `artifact_type`
- `mime_type`
- `byte_size`
- `created_at`
- `access.type`
- `access.url`
- `access.expires_at`
- `metadata`

## 7. 生命周期

### 7.1 创建

artifact 创建流程：

1. device runtime 执行 capability
2. 生成本地文件或结构化结果
3. 上传对象到 private bucket
4. 写入 artifact metadata
5. 将 `artifact_id` 回写到 `job_result`

### 7.2 读取

读取流程：

1. LLM 调用 `get_artifact(artifact_id)`
2. `MCP Service` 验证 `user_id`
3. 读取 artifact metadata
4. 校验过期状态与删除状态
5. 签发短时 URL
6. 写入 `artifact_access_logs`
7. 返回 access descriptor

### 7.3 回收

清理任务至少要处理：

- `ephemeral` artifact 自动过期
- 已软删除对象的物理删除
- 对应 metadata 的标记与审计

删除策略：

- 先标记 `deleted_at`
- 再异步删除 storage 对象
- 保留审计日志

## 8. 审计与可观测性

每次 `get_artifact()` 至少记录：

- `request_id`
- `user_id`
- `session_id`
- `artifact_id`
- `device_id`
- `job_id`
- `access_type`
- `signed_url_ttl_seconds`
- `result`

建议指标：

- `artifact_access_request_total`
- `artifact_access_success_total`
- `artifact_access_denied_total`
- `artifact_access_expired_total`
- `artifact_signed_url_ttl_seconds`

## 9. 风险与防护

### 9.1 风险

- 签名 URL 被转发
- bucket 被误设成公开
- artifact metadata 与 storage 对象不一致
- 跨用户读取被错误放开

### 9.2 防护

- bucket 必须 private
- 所有读取经过服务端 user ownership 校验
- signed URL TTL 尽量短
- `artifact_access_logs` 默认开启
- 对高敏感 artifact 类型预留二次确认或更短 TTL

## 10. v1 / v2 / v3 演进

### 10.1 v1

- 只支持 one-shot artifact 读取
- 结果形态以图片、截图、JSON 为主
- 通过 `get_artifact()` 返回短时 URL

### 10.2 v2

- 支持与媒体会话相关的录制片段、快照和回放 artifact
- `Media Session` 结束后可生成 session-level artifact

### 10.3 v3

- 支持更细粒度风险分类
- 对高风险 action 结果增加更严格访问策略
- 为 inference 生成的派生 artifact 增加 lineage metadata

## 11. 实现检查表

- `Storage bucket` 为 private
- `artifacts` 表带 `user_id`
- `artifact_access_logs` 已建表
- `get_artifact()` 只返回短时 URL
- 所有错误码稳定且机器可读
- 清理任务支持 retention class
