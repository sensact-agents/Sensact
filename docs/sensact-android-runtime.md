# Sensact Android Runtime 模块设计

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-data-model.md](/Users/luolingfeng/Sensact/docs/sensact-data-model.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)

## 1. 目标

这份文档定义 Android 参考运行时的内部模块边界、生命周期和能力执行模型，目标是：

- 支持 v1 的登录、注册、能力发现和 one-shot 执行
- 为 v2 的实时媒体和 v3 的高级 action 留出稳定扩展位
- 避免 UI、权限、作业执行、上传链路强耦合

## 2. 运行时职责

Android runtime 负责：

- 持有 `Supabase Auth` 用户登录态
- 注册当前设备并上报 capability 与 snapshot
- 接收分发给本机的 jobs
- 执行 `camera_capture`、`find_contact`、`screen_capture`
- 上传 artifact 并回写结果
- 把权限状态和阻塞原因反馈给云端

它不负责：

- 决定业务策略
- 解释复杂自然语言
- 替代云端的 job orchestrator

## 3. 模块总览

推荐模块：

- `app`
  - Android UI、navigation、settings
- `runtime-core`
  - 运行时主调度、生命周期、session 管理
- `runtime-data`
  - `Supabase` 客户端、repository、DTO 映射
- `runtime-capability`
  - capability 注册、handler 接口、handler 实现
- `runtime-media`
  - v2+ 的音视频与 `WebRTC`
- `runtime-diagnostics`
  - 日志、metrics、debug screens

## 4. 核心模块设计

### 4.1 `runtime-core`

这是运行时主入口，建议包含：

- `RuntimeCoordinator`
  - 统一启动/停止 runtime
- `SessionManager`
  - 管理 `Supabase Auth` 登录态和 token 刷新
- `DeviceRegistrar`
  - upsert device、heartbeat、snapshot
- `JobSubscriptionManager`
  - 订阅 Realtime job 流
- `JobExecutor`
  - 把 job 分发到 capability handler
- `ArtifactPipeline`
  - 上传文件并写回 artifact metadata

### 4.2 `runtime-data`

抽象所有后端访问，建议拆成：

- `AuthRepository`
- `DeviceRepository`
- `CapabilityRepository`
- `JobRepository`
- `ArtifactRepository`
- `AuditRepository`

规则：

- UI 不直接访问 `Supabase`
- handler 不直接拼 SQL 或表名
- 所有后端交互通过 repository 层封装

### 4.3 `runtime-capability`

定义统一 handler 协议：

```kotlin
interface CapabilityHandler {
    val capabilityKey: String
    suspend fun describe(): CapabilityDescriptor
    suspend fun checkAvailability(): AvailabilityResult
    suspend fun validateInput(input: JsonObject): ValidationResult
    suspend fun execute(input: JsonObject, context: CapabilityContext): CapabilityExecutionResult
}
```

v1 的实现：

- `CameraCaptureHandler`
- `FindContactHandler`
- `ScreenCaptureHandler`

### 4.4 `runtime-media`

v1 只需要保留接口和空实现边界：

- `MediaSessionManager`
- `ScreenStreamController`
- `AudioStreamController`
- `WebRtcTransport`

v2 再正式接入。

### 4.5 `runtime-diagnostics`

建议提供：

- 本地日志面板
- 最近 jobs 列表
- 最近 capability sync 结果
- 权限状态面板
- artifact 上传状态面板

这会显著提高 v1 联调效率。

## 5. 生命周期设计

### 5.1 启动流程

```mermaid
sequenceDiagram
    participant App as Android App
    participant Core as RuntimeCoordinator
    participant Session as SessionManager
    participant Registrar as DeviceRegistrar
    participant Jobs as JobSubscriptionManager

    App->>Core: start()
    Core->>Session: ensureLoggedIn()
    Session-->>Core: user session
    Core->>Registrar: registerDevice()
    Registrar-->>Core: device_id
    Core->>Registrar: syncCapabilities()
    Core->>Jobs: subscribeJobs(device_id)
```

### 5.2 运行态

运行态需要维持：

- token 刷新
- heartbeat
- snapshot 更新
- Realtime 订阅
- job 消费

### 5.3 停止流程

停止时至少做：

- 取消 job 订阅
- flush 未完成日志
- 发送 offline presence

### 5.4 前后台策略

v1 建议：

- 前台运行优先
- 后台尽量保持轻量 heartbeat
- 不承诺复杂长期保活

v2 再引入正式前台服务与长期媒体能力。

## 6. 作业执行路径

### 6.1 Job 消费

`JobSubscriptionManager` 从 `Supabase Realtime` 收到事件后：

1. 校验 `device_id`
2. 拉取完整 job 数据
3. 交给 `JobExecutor`

### 6.2 JobExecutor 流程

```mermaid
flowchart TD
    A[Receive job] --> B[Resolve handler]
    B --> C[Check availability]
    C --> D[Validate input]
    D --> E[Execute capability]
    E --> F[Normalize result]
    F --> G[Upload artifacts if needed]
    G --> H[Write job result]
    H --> I[Emit job event + audit]
```

### 6.3 结果归一化

handler 原始输出统一转换成：

- `StructuredResult`
- `ArtifactResult`
- `MixedResult`

避免各 handler 各自定义返回形状。

## 7. Capability Handler 设计

### 7.1 `CameraCaptureHandler`

职责：

- 检查 camera 权限
- 打开主摄或前摄
- 采集单张照片
- 输出本地临时文件
- 交给 `ArtifactPipeline`

依赖：

- CameraX 或等价相机栈
- 权限状态读取器

### 7.2 `FindContactHandler`

职责：

- 检查 contacts 权限
- 用 query 在本地通讯录检索
- 输出结构化匹配列表

输出要求：

- 姓名
- 电话数组
- 不返回多余隐私字段

### 7.3 `ScreenCaptureHandler`

职责：

- 检查 screen capture 授权态
- 发起单次截屏
- 输出本地图片文件
- 交给 `ArtifactPipeline`

风险：

- Android 的 screen capture 通常依赖系统授权流程
- v1 需要把“尚未授权”解释成稳定的 blocked reason

## 8. 权限管理

建议集中到 `PermissionMonitor`：

- `camera`
- `contacts`
- `screen_capture`
- 后续 `microphone`

统一输出：

- `granted`
- `denied`
- `restricted`
- `unknown`

并映射到 capability availability：

- `available`
- `blocked`
- `unavailable`

这样 MCP 侧看到的是统一阻塞语义，而不是 Android 细节。

## 9. Snapshot 与 Presence

### 9.1 Snapshot 更新时机

建议在以下时机更新：

- runtime 启动完成
- 权限变化
- capability sync 完成
- job 执行前后
- 网络状态变化

### 9.2 Presence 更新时机

建议在以下时机上报：

- 启动上线
- 定时 heartbeat
- 进入 offline

### 9.3 Snapshot 内容

至少包含：

- online
- battery_level
- network_type
- permission_summary
- blocked_capabilities
- current_runtime_state

## 10. Artifact 上传链路

`ArtifactPipeline` 固定分成三步：

1. 本地生成文件
2. 上传 `Supabase Storage`
3. 写回 `artifacts` 元数据和 `job_results`

推荐抽象：

- `ArtifactBuilder`
- `ArtifactUploader`
- `ArtifactMetadataWriter`

规则：

- handler 不直接写数据库
- handler 只返回本地结果与 metadata
- 上传与 DB 写回由统一 pipeline 处理

## 11. 并发与线程模型

建议：

- job dispatch 使用单独 coroutine scope
- 每个 job 在独立 child scope 执行
- 相机、屏幕采集等硬件资源使用串行访问控制

v1 不建议：

- 同时并行运行多个高资源 handler

推荐加一个 `CapabilityExecutionMutex`：

- camera 系列共享一把锁
- screen capture 单独一把锁

## 12. 错误处理

Android runtime 内部错误应先标准化再回写：

- `permission_denied`
- `device_offline`
- `invalid_input`
- `execution_failed`
- `artifact_upload_failed`

本地异常不能直接原样暴露给 MCP。

建议统一：

- `DomainError`
- `JobFailureReason`
- `CapabilityBlockedReason`

## 13. 配置模型

建议把运行时配置集中到：

- API base URLs
- Realtime channel names
- heartbeat interval
- artifact upload bucket
- logging level
- feature flags

避免散落在多个 handler 或 Activity 中。

## 14. UI 与 Runtime 的边界

UI 层只负责：

- 登录
- 展示 runtime 状态
- 展示权限与诊断
- 触发必要系统授权

UI 不应直接：

- 消费 jobs
- 上传 artifact
- 直接操作 capability handler

这些都应通过 `RuntimeCoordinator` 暴露的状态和命令桥接。

## 15. v1 到 v3 演进

### 15.1 v1

必须先稳定：

- `SessionManager`
- `DeviceRegistrar`
- `JobSubscriptionManager`
- `JobExecutor`
- `CameraCaptureHandler`
- `FindContactHandler`
- `ScreenCaptureHandler`
- `ArtifactPipeline`

### 15.2 v2

新增：

- 前台服务化 runtime
- `MediaSessionManager`
- `WebRtcTransport`

### 15.3 v3

新增：

- `ActionHandler` 家族
- `StreamCapabilityHandler`
- 更细粒度 policy / approval 协同

## 16. 推荐落地顺序

1. 先实现 `SessionManager` 和 `DeviceRegistrar`
2. 再实现 capability registry 与 snapshot sync
3. 再实现 job subscription + `JobExecutor`
4. 落地三个 v1 handlers
5. 接上 artifact pipeline
6. 最后补 diagnostics UI

## 17. 结论

Android runtime 的关键不是把所有能力都先堆进去，而是把运行时主干做稳：

- 登录态独立
- 注册独立
- job 消费独立
- handler 插件化
- artifact 上传独立

只要这五件事边界清楚，v1 能稳定闭环，v2/v3 也能在同一 runtime 上继续演进。
