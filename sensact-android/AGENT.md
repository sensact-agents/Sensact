# sensact-android Agent Guide

本文件定义 `sensact-android/` 的统一实现规范。它服务于整个 Android 项目，不只是当前已存在的 `webrtc` 模块。

目标：
- 让 Android 端始终围绕 runtime 业务闭环建设
- 保持模块边界、文件结构和实现方式一致
- 避免把职责散落到 Activity、Composable、ViewModel 或零散 util
- 避免为了“分层完整”引入空壳 `UseCase`

## 1. Source of Truth

开始实现前按以下顺序阅读并服从：

1. [android_tech_design.md](/Users/luolingfeng/Sensact/sensact-android/docs/android_tech_design.md)
2. [sensact-android-runtime.md](/Users/luolingfeng/Sensact/docs/sensact-android-runtime.md)

如果 runtime 业务规则与旧的 `webrtc` 局部实现习惯冲突，以 runtime 文档为准。

## 2. Business Priority

Android 端当前的首要目标不是泛化 UI，而是完成 runtime 闭环。v1 的默认实现方向必须覆盖：

- `Supabase Auth` 登录态持有与刷新
- 设备注册、heartbeat、snapshot、capability 上报
- `JobSubscriptionManager -> JobExecutor -> CapabilityHandler` 主链路
- `CameraCaptureHandler`
- `FindContactHandler`
- `ScreenCaptureHandler`
- `ArtifactPipeline` 上传文件并回写 metadata / result
- `PermissionMonitor` 统一维护 `camera`、`contacts`、`screen_capture` 权限状态与 blocked reason

禁止把以上职责直接写进：

- `Activity`
- `Composable`
- `ViewModel`
- 零散 util / helper

## 3. Default Architecture Rules

- 默认链路是 `Composable -> ViewModel -> Repository`
- `UseCase` 不是默认层，只能用于复杂业务编排
- 缺少 `UseCase` 不是问题，职责不清才是问题
- 不要为了“更 Clean Architecture”增加空壳封装

只在以下场景允许引入 `UseCase` / `Coordinator` / `Orchestrator`：

- 协调两个及以上 repository / controller
- 需要事务边界、补偿、重试、幂等
- 多入口复用同一业务规则
- 逻辑需要脱离单个 UI 生命周期存在

禁止新增：

- `BaseUseCase`
- 单仓储透传型 `RefreshXxxUseCase`
- 单仓储透传型 `LoadXxxUseCase`
- 只是改参数名或转发 DTO 的 wrapper

runtime 默认同样遵守 `ViewModel -> Repository`。只有复杂编排才允许额外的 `UseCase` / `Coordinator` / `Orchestrator`。

## 4. Runtime Module Roadmap

未来 Android runtime 必须沿这条主线演进，这不是建议，而是硬约束：

### `runtime-core`

只负责：

- `RuntimeCoordinator`
- `SessionManager`
- `DeviceRegistrar`
- `JobSubscriptionManager`
- `JobExecutor`
- `ArtifactPipeline` 编排

不要在这里放：

- 具体 UI
- SQL / 表结构拼接
- capability 细节实现

### `runtime-data`

只负责：

- all repositories
- `Supabase` access
- DTO mapping
- artifact / job / auth / device / capability / audit 数据访问

不要在这里放：

- Compose state
- Activity / ViewModel 逻辑
- 媒体 runtime 控制

### `runtime-capability`

只负责：

- `CapabilityHandler` 协议
- capability descriptor / availability / validation / execution result
- `CameraCaptureHandler`
- `FindContactHandler`
- `ScreenCaptureHandler`

不要在这里放：

- 直接数据库写入
- Realtime 订阅逻辑
- 页面状态管理

### `runtime-media`

只负责：

- v2+ realtime media
- `WebRTC` media transport
- `MediaSessionManager`
- `ScreenStreamController`
- `AudioStreamController`

### `runtime-diagnostics`

只负责：

- logs
- metrics
- debug panels
- recent jobs / capability sync / permission / artifact status diagnostics

新功能默认先落到上述 runtime 模块。只有在实现说明中明确解释原因，才允许继续堆在 `app` 或 `webrtc/*`。

## 5. Existing `webrtc` Modules vs Runtime Backbone

`webrtc` 是当前已存在的特化能力模块，不是未来所有 Android 能力的结构模板。

### `webrtc/core`

继续承担：

- signaling repository
- runtime controller
- room / token / signal / runtime state model
- 与 WebRTC SDK、Supabase signaling 的集成

### `webrtc/compose`

继续承担：

- Compose route
- ViewModel
- UiState
- WebRTC 页面编排与展示

### Mandatory interpretation

- `webrtc` 是现有 feature vertical slice
- `runtime-core / runtime-data / runtime-capability / runtime-media / runtime-diagnostics` 才是未来 Android 全局业务主干
- 未来 `camera / contacts / screenshot / job / artifact` 不允许直接复制 `webrtc` 结构到 `app` 中实现

## 6. Job Execution Rules

- job 只能由订阅器拉取并交给 `JobExecutor`
- `JobExecutor` 负责 resolve handler、availability check、input validation、execute、result normalization
- handler 不直接写数据库
- handler 只返回本地执行结果与 metadata
- artifact 上传必须走 `ArtifactPipeline`
- job result、artifact metadata、audit 写回应通过 repository / pipeline 完成

## 7. Permission Rules

- 权限检查集中到 `PermissionMonitor` 或等价统一入口
- 不允许在每个 handler / screen / ViewModel 中各自维护权限真相
- 权限状态必须能映射成稳定 blocked reason
- v1 至少统一覆盖：
  - `camera`
  - `contacts`
  - `screen_capture`

## 8. UI Boundary Rules

- UI 只展示 runtime 状态、权限状态、最近任务和诊断信息
- UI 不直接消费 jobs
- UI 不直接上传 artifact
- UI 不直接操作 capability handler
- UI 通过 `RuntimeCoordinator`、ViewModel、Repository 暴露的状态和命令桥接业务

## 9. Error Rules

- 使用 runtime 文档里的统一错误语义
- 至少对齐：
  - `permission_denied`
  - `artifact_upload_failed`
  - 其他 job failure reason 标准化结果
- 先标准化错误，再回写 job result
- 不允许让每个 handler 自定义一套随意的失败格式

## 10. File and Naming Rules

- 一个文件一个主职责
- 包路径优先按 feature，再按职责
- 具体命名优先，不用 `Base*` / `Common*` / `Utils*`
- 推荐文件名：
  - `FeatureRoute.kt`
  - `FeatureViewModel.kt`
  - `FeatureUiState.kt`
  - `XxxRepository.kt`
  - `AndroidXxxController.kt`
  - `FeatureModule.kt`
  - `CameraCaptureHandler.kt`
  - `JobExecutor.kt`
  - `PermissionMonitor.kt`
  - `ArtifactPipeline.kt`

## 11. Dependency Injection Rules

- Koin module 只做绑定
- 不在 DI module 里写业务逻辑
- 接口和实现绑定尽量靠近模块边界
- runtime 模块新增依赖时，先放到对应模块自己的 `di/` 或装配入口，不要先塞进 `app`

## 12. Implementation Order

实现顺序必须遵守：

1. session / device registration
2. capability sync
3. job subscription + executor
4. v1 handlers
5. artifact pipeline
6. diagnostics

不要跳过前置主干直接堆 capability 页面。

## 13. Change Rules for Agents

新增实现前先判断：

- 是不是可以直接扩展现有 `ViewModel -> Repository` 路径
- 是不是误把 UI 逻辑写进 `core`
- 是不是误把 SDK 细节暴露到 `compose`
- 是不是新增了没有必要的 `UseCase`
- 是不是把 runtime 业务错误地放回了 `app`
- 是不是应该落到 `runtime-*` 模块而不是继续堆在 `webrtc/*`

新增 runtime 能力时，必须在说明里写清：

- 落在哪个 runtime 模块
- 涉及哪个 handler / repository / controller
- 依赖哪些权限
- artifact 形态是什么
- blocked reason 是什么

新增 job 流程时，必须说明：

- 输入校验点
- 执行路径
- 结果写回点

如果要新增模块，必须先说明：

- 为什么包拆分不够
- 新模块边界是什么
- 它依赖谁、被谁依赖

## 14. Verification Commands

常用验证命令：

```bash
./gradlew tasks
./gradlew :app:tasks
./gradlew :webrtc:core:tasks
./gradlew :webrtc:compose:tasks
```

做 Android 相关变更后，至少跑受影响模块的 Gradle 验证任务再声称完成。

修改 Android 架构文档或 agent 规则后，还应自查：

- source-of-truth 顺序是否一致
- runtime 五模块是否仍然是默认主线
- `webrtc` 是否仍被描述为现有特化模块，而不是全局默认模板
