# Sensact Remote MCP 设备平台产品设计文档

- 文档版本：v3.0
- 更新日期：2026-03-10
- 适用范围：`Sensact MCP Server`、`Sensact` Android 参考运行时、Supabase 后端、后续 iOS/desktop 运行时
- 文档目标：定义基于 `Supabase OAuth + Remote MCP` 的设备归属模型、能力目录、调用闭环与 v1-v3 路线图
- 关联文档：
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
  - [sensact-oauth-consent.md](/Users/luolingfeng/Sensact/docs/sensact-oauth-consent.md)

## 1. 产品概述

`Sensact` 是一套让 `LLM` 通过标准 `remote MCP` 发现并调用用户真实设备能力的产品系统。v1 采用 Supabase 官方支持的主链路：

- `Sensact MCP Server` 部署在 `Supabase Edge Functions`
- `Supabase Auth` 作为 `MCP OAuth / authorization server`
- 用户在 device runtime 上通过 `Supabase Auth` 登录
- 用户在支持 `remote MCP` 的客户端中添加 `Sensact MCP Server` URL，并通过浏览器完成 Supabase 授权
- 授权完成后，MCP 客户端基于当前 OAuth 身份访问该 `user_id` 下的 devices、capabilities、artifacts 和 jobs 结果

v1 不再把以下方式作为主路径：

- 用户手动填写 `API key`
- 客户端手动复制或注入 `Supabase access token`
- 自定义 `MCP access token` 交换层
- 非标准的“兼容包装 token”

## 2. 产品愿景

`Sensact` 的目标是建立一层标准化的“LLM 到用户设备能力网络”的桥梁：

- 用户不需要为每个模型单独编写设备集成
- 设备能力通过标准 `remote MCP` 暴露给模型
- `Supabase Auth` 统一承接用户登录与 MCP 授权
- 云端负责发现、鉴权、调度、结果回传和审计
- 媒体结果通过 artifact 或后续 `WebRTC` 回传给 LLM

理想体验是：

1. 用户登录自己的手机或电脑
2. 设备自动出现在账号下的设备目录中
3. 用户在 `Codex`、`Claude` 等支持 remote MCP 的客户端里添加 `Sensact MCP Server`
4. 客户端跳转到 Supabase 授权页完成登录和授权
5. LLM 立刻可以查询设备并调用能力

## 3. 产品答案

当前 LLM 调用真实设备时，常见问题包括：

1. 设备接入依赖私有实现，模型很难统一发现
2. 登录、发现、能力调用与结果回传经常分裂成多套协议
3. 同一用户多设备难以形成统一的 AI 调用视图
4. 媒体结果与结构化结果缺少统一回传模型
5. 集成链路经常偏离 MCP 官方模式，接入心智负担高

`Sensact` 的产品答案是：

- 直接采用 `Supabase Auth` 作为用户和设备的统一身份源
- 直接采用 `remote MCP` 作为 LLM 访问协议
- 让 `Supabase Auth` 承接 MCP OAuth discovery、authorization、token、refresh
- 让设备注册结果按 `user_id` 归属到用户
- 让 `MCP Session` 直接继承 OAuth 身份对应的 `user_id`
- 用标准 capability 目录暴露设备能力
- 用 `MCP` 承载控制与结果读取，用 artifact 或后续 `WebRTC` 承载媒体结果

## 4. 目标用户与角色

### 4.1 目标用户

- 个人用户：希望把自己的手机或电脑直接交给 LLM 使用
- 开发者：需要快速验证 LLM 与真实设备联动
- 测试或运维人员：关注设备在线状态、权限阻塞和调用稳定性

### 4.2 固定角色

- `Supabase User`
  - 平台中的用户主体
- `OAuth Session`
  - 用户在浏览器和 MCP 客户端中的授权会话
- `MCP Session`
  - 由 remote MCP 客户端建立的服务端会话
- `Registered Device`
  - 已登录并归属到某个 `user_id` 的设备
- `Capability`
  - 设备对外暴露的单个可调用能力
- `Device Job`
  - 一次由云端下发给设备执行的能力调用请求
- `Artifact`
  - 照片、截图、录音、分析结果文件等可回传产物
- `Media Session`
  - 仅用于 v2+ 实时音视频场景的媒体会话

## 5. 产品定位与边界

### 5.1 产品定位

`Sensact` 的定位是“Supabase 托管的 remote MCP 设备能力桥接层”：

- 对 LLM 来说，它是一个标准 `remote MCP server`
- 对 Supabase 来说，它由 `Edge Functions + Auth + Postgres + Realtime + Storage` 组成
- 对设备来说，它是一套登录、注册、能力上报、任务执行和结果上传协议
- 对用户来说，它是一条从授权到设备可用再到能力调用的最短路径

Android 是 v1 的首个参考运行时，但产品定义不把平台能力写死在 Android 上。后续 iOS、desktop 或其他运行时只要遵守同一套登录、注册和能力目录协议，就能接入同一个控制面。

### 5.2 v1 产品目标

- 用户可以在设备端通过 `Supabase Auth` 登录
- 设备可以注册到云端并归属到当前用户
- 用户可以在支持 `remote MCP` 的客户端中添加 `Sensact MCP Server` URL
- MCP 客户端可以通过 Supabase OAuth 完成 discovery、授权、token 获取与 refresh
- LLM 可以通过 `list_devices()` 和 `list_device_capabilities(device_id)` 发现该用户全部设备及能力
- Android 参考运行时可以完成三项基础能力调用：
  - 打开摄像头拍一张照片并回传给 LLM
  - 按姓名查找联系人并返回电话号码
  - 截取当前屏幕并回传给 LLM

### 5.3 v1 非目标

- 不做用户手动 token 注入
- 不做 per-agent 设备授权
- 不做 group / workspace scope 切换
- 不做实时音频或视频传输
- 不做复杂远程控制，例如模拟点击、鼠标控制、系统深层操作
- 不把 `MCP` 变成实时媒体通道

## 6. 核心概念模型

系统在产品层采用以下固定对象：

- `Supabase User`
- `OAuth Authorization`
- `MCP Session`
- `Registered Device`
- `Capability Category`
- `Capability`
- `Device Snapshot`
- `Device Job`
- `Artifact`
- `Media Session`

v1 的用户作用域模型有两个明确约束：

- `MCP Session` 默认继承当前 OAuth 身份对应 `user_id` 下全部已注册设备的可见范围
- v1 不支持把某台设备只授权给某一个特定 LLM 或某一个特定会话

## 7. 产品主链路

### 7.1 设备登录与注册

1. 用户在 device runtime 上通过 `Supabase Auth` 登录
2. runtime 刷新并持有当前用户会话
3. device 将自身信息、能力目录和最新状态写入 `Supabase`
4. 云端把该设备记录归属到当前 `user_id`
5. 设备出现在该用户的设备目录中

### 7.2 MCP 授权与连接

1. 用户在支持 remote MCP 的客户端中添加 `Sensact MCP Server` URL
2. 客户端对未认证 MCP 请求收到 `401 + WWW-Authenticate`
3. 客户端通过 `resource_metadata` 发现 protected resource metadata
4. 客户端再发现 `Supabase Auth` 的 OAuth metadata
5. 客户端打开浏览器，用户完成 Supabase 登录与授权
6. 客户端拿到 access token / refresh token
7. 客户端连接 `Sensact MCP Server`
8. 服务端基于当前 OAuth 身份建立 `MCP Session`

### 7.3 能力发现

1. LLM 调用 `list_devices()`
2. 服务端返回当前 `user_id` 下全部在线或可见设备
3. LLM 针对目标设备调用 `list_device_capabilities(device_id)`
4. 服务端返回该设备的 capability 列表、当前可用状态和阻塞原因

### 7.4 能力调用与结果回传

1. LLM 调用 `invoke_device_capability(device_id, capability, input)`
2. `Sensact MCP Server` 创建 `device_job`
3. 设备通过 `Realtime` 接收 job
4. 设备执行后回写结构化结果或 artifact
5. 服务端返回结构化结果、artifact 引用或混合结果
6. 如需读取媒体，LLM 再调用 `get_artifact(artifact_id)`

## 8. 能力模型

### 8.1 顶层能力分类

`Sensact` 采用按产品 domain 分类的 capability taxonomy。顶层类别固定为：

- `vision`
- `voice`
- `contacts`
- `device`
- `action`

### 8.2 各类能力范围

- `vision`
  - `camera_capture`
  - `screen_capture`
  - `screen_record`
  - `image_inference`
  - `livestream_inference`
- `voice`
  - `audio_record`
  - `realtime_tts_playback`
  - `audio_inference`
- `contacts`
  - `find_contact`
- `device`
  - `artifact_upload`
  - `device_health`
- `action`
  - v1 不进入正式范围
  - v3 才进入模拟点击、指针控制、复杂动作编排

### 8.3 通用 capability 字段

每个能力实例都必须注册以下通用字段：

- `capability_id`
- `category`
- `name`
- `availability`
- `risk_level`
- `input_schema`
- `output_schema`
- `artifact_types`
- `supports_stream`
- `unavailable_reason`

## 9. 版本路线图

### 9.1 v1

- `Supabase Edge Function MCP Gateway`
- `Supabase OAuth remote MCP auth`
- Android 基础 one-shot capability invocation
- artifact 回传和短时 `signed_url`

### 9.2 v2

- `WebRTC` 实时音频 / 视频
- `create_media_session` / `get_media_session` / `close_media_session`
- `Supabase Realtime` 承接 signaling state

### 9.3 v3

- 高级 `action`
- 实时视频 inference orchestration
- 更严格的风险确认和策略控制

## 10. 产品成功标准

- 用户能通过官方 remote MCP 授权流程连接 `Sensact MCP Server`
- device 注册成功率稳定
- `list_devices()` 能准确返回当前用户设备
- `invoke_device_capability()` 能稳定返回结构化结果或 artifact 引用
- 用户不需要手动复制 token 或配置 API key
- v2/v3 不推翻 v1 的数据模型和控制面边界
