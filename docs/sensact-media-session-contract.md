# Sensact Media Session 与 Signaling 契约

- 文档状态：Draft
- 更新日期：2026-03-10
- 关联文档：
  - [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
  - [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
  - [sensact-mcp-service-internals.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-service-internals.md)

## 1. 目标

这份文档定义 v2 `Media Session` 的最小契约，固定：

- `MCP` 如何创建、查询、关闭媒体会话
- signaling 需要交换哪些状态
- `MCP Service`、device runtime、WebRTC plane 的边界

v1 不实现实时媒体，但 v2 之后必须沿用本文的对象模型，避免另起一套流式协议。

## 2. 设计原则

- 控制面和媒体面分离：控制与授权走 `MCP`，媒体帧走 `WebRTC`
- 用户作用域不变：媒体会话仍然受当前 `user_id` 约束
- 一台设备一条主会话：v2 默认一台设备同一时刻只允许一个 active media session
- 显式状态机：session、participant、track 都有稳定状态
- 降级可读：即使媒体链路失败，LLM 也应收到机器可读原因

## 3. 核心对象

### 3.1 Media Session

最小字段：

- `media_session_id`
- `user_id`
- `device_id`
- `session_type`
- `status`
- `requested_modalities`
- `requested_tracks`
- `transport`
- `created_at`
- `expires_at`
- `closed_at`
- `close_reason`

### 3.2 Participant

v2 先固定两类：

- `llm_client`
- `device_runtime`

### 3.3 Track

每个 session 可以包含多个 track：

- `audio_in`
- `audio_out`
- `video_main`
- `screen_share`

## 4. 会话类型

### 4.1 v2 支持

- `audio_call`
- `video_call`
- `screen_share`
- `audio_video_call`

### 4.2 v3 扩展

- `inference_stream`
- `interactive_action_stream`

## 5. 状态机

### 5.1 Session 状态

- `creating`
- `awaiting_device`
- `signaling`
- `active`
- `closing`
- `closed`
- `failed`

### 5.2 Participant 状态

- `invited`
- `joined`
- `left`
- `failed`

### 5.3 Track 状态

- `requested`
- `negotiating`
- `live`
- `muted`
- `ended`
- `failed`

## 6. MCP 控制接口

### 6.1 `create_media_session`

输入目标：

- 指定 `device_id`
- 指定 `session_type`
- 指定请求的音频/视频/screen tracks
- 指定 session 过期窗口

输出目标：

- `media_session_id`
- 当前状态
- signaling descriptor
- 设备是否已接受

### 6.2 `get_media_session`

用于：

- 查询当前状态
- 获取最新 signaling token / descriptor
- 读取当前 tracks 和 failure reason

### 6.3 `close_media_session`

用于：

- 主动关闭 session
- 回收 signaling 状态
- 标记 `closed_at` 和 `close_reason`

## 7. Signaling 边界

### 7.1 MCP Service 负责

- 校验用户与设备归属
- 创建 `media_sessions`
- 返回 signaling descriptor
- 聚合 session 状态到 `get_media_session`

### 7.2 Device Runtime 负责

- 接收 session 邀请
- 申请本地媒体权限
- 生成或消费 SDP/ICE 信息
- 回写 participant 和 track 状态

### 7.3 WebRTC Plane 负责

- 交换 SDP
- 交换 ICE candidates
- 建立 peer connection
- 在需要时接入 SFU

`MCP Service` 不承载 RTP，也不直接转发媒体帧。

## 8. 建议 signaling descriptor

v2 建议在 `create_media_session` 和 `get_media_session` 中返回：

```json
{
  "transport": "webrtc",
  "signaling_mode": "supabase_realtime",
  "session_channel": "media_session:ms_123",
  "offer_role": "llm_client",
  "ice_servers": [
    {
      "urls": ["stun:stun.l.google.com:19302"]
    }
  ]
}
```

说明：

- `transport`
  - v2 固定为 `webrtc`
- `signaling_mode`
  - 初期可直接用 `Supabase Realtime`
- `session_channel`
  - 双方交换 signaling message 的逻辑通道
- `offer_role`
  - 指定默认由哪一侧先发 offer
- `ice_servers`
  - 会话可用的 STUN/TURN 配置

## 9. 建议 signaling message 类型

至少支持：

- `session_invite`
- `session_accept`
- `session_reject`
- `sdp_offer`
- `sdp_answer`
- `ice_candidate`
- `track_state_changed`
- `session_closed`
- `session_failed`

每条消息至少包含：

- `media_session_id`
- `message_type`
- `sender_type`
- `created_at`
- `payload`

## 10. 失败语义

稳定错误码至少包括：

- `media_session_not_found`
- `media_session_forbidden`
- `media_session_conflict`
- `media_permission_denied`
- `media_signaling_timeout`
- `media_transport_failed`
- `media_session_closed`

`failed_reason` 必须可机器读取，不应只返回自然语言。

## 11. 与 v1 artifact 模型的关系

- v2 实时媒体不替代 v1 的 artifact 返回
- 会话期间的关键截图、录音片段、录屏片段仍可沉淀为 artifact
- session 结束后可以生成 `session_summary_artifact`

## 12. 最小落地范围

v2 第一阶段建议只做：

- `audio_video_call`
- `screen_share`
- `Supabase Realtime` signaling
- 基础 STUN/TURN 配置
- `create_media_session` / `get_media_session` / `close_media_session`

先不做：

- 多设备会控
- 多 participant 房间
- 服务端混流
- 长时间会话录制编排

## 13. 实现检查表

- session 表与 participant/track 表边界固定
- signaling descriptor 可通过 MCP 返回
- device runtime 能回写 session 状态
- 失败码稳定
- 关闭流程会正确回收资源
