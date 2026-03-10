export type Platform = "android" | "ios" | "desktop";
export type DeviceStatus = "active" | "offline" | "revoked";
export type PermissionState = "granted" | "denied" | "restricted" | "unknown";
export type CapabilityCategory = "vision" | "voice" | "contacts" | "device" | "action";
export type RiskLevel = "low" | "moderate" | "high";
export type CapabilityAvailability = "available" | "blocked" | "unavailable";
export type ArtifactType = "image" | "audio" | "video" | "json";
export type InvokeResultType = "structured" | "artifact" | "mixed";
export type MediaSessionType = "audio_call" | "video_call" | "screen_share" | "audio_video_call";
export type MediaSessionStatus =
  | "creating"
  | "awaiting_device"
  | "signaling"
  | "active"
  | "closing"
  | "closed"
  | "failed";
export type ParticipantType = "llm_client" | "device_runtime";
export type ParticipantStatus = "invited" | "joined" | "left" | "failed";
export type TrackType = "audio_in" | "audio_out" | "video_main" | "screen_share";
export type TrackStatus = "requested" | "negotiating" | "live" | "muted" | "ended" | "failed";

export interface ErrorDetails {
  [key: string]: unknown;
}

export interface ToolError {
  code: string;
  message: string;
  details: ErrorDetails;
}

export interface SuccessEnvelope<TData> {
  ok: true;
  request_id: string;
  data: TData;
  error: null;
}

export interface FailureEnvelope {
  ok: false;
  request_id: string;
  data: null;
  error: ToolError;
}

export type ToolResult<TData> = SuccessEnvelope<TData> | FailureEnvelope;

export interface DeviceSummary {
  device_id: string;
  name: string;
  platform: Platform;
  status: DeviceStatus;
  online: boolean;
  last_seen_at: string | null;
  permission_summary: Record<string, PermissionState>;
  blocked_capabilities: string[];
}

export interface CapabilityDescriptor {
  capability_id: string;
  capability_key: string;
  category: CapabilityCategory;
  name: string;
  risk_level: RiskLevel;
  availability: CapabilityAvailability;
  supports_stream: boolean;
  input_schema: Record<string, unknown>;
  output_schema: Record<string, unknown>;
  artifact_types: ArtifactType[];
  unavailable_reason: string | null;
}

export interface ArtifactDescriptor {
  artifact_id: string;
  artifact_type: ArtifactType;
  mime_type: string;
}

export interface SignedArtifactAccess {
  type: "signed_url";
  url: string;
  expires_at: string;
}

export interface ListDevicesInput {
  include_offline?: boolean;
}

export interface ListDevicesData {
  devices: DeviceSummary[];
}

export interface ListDeviceCapabilitiesInput {
  device_id: string;
}

export interface ListDeviceCapabilitiesData {
  device_id: string;
  capabilities: CapabilityDescriptor[];
}

export interface InvokeDeviceCapabilityInput {
  device_id: string;
  capability: string;
  input: Record<string, unknown>;
  idempotency_key?: string;
}

export interface InvokeDeviceCapabilityData {
  job_id: string;
  device_id: string;
  capability: string;
  status: "succeeded";
  result_type: InvokeResultType;
  structured_result: Record<string, unknown> | null;
  artifacts: ArtifactDescriptor[];
  summary: string;
}

export interface GetArtifactInput {
  artifact_id: string;
}

export interface GetArtifactData {
  artifact_id: string;
  artifact_type: ArtifactType;
  mime_type: string;
  byte_size: number | null;
  created_at: string;
  access: SignedArtifactAccess;
  metadata: Record<string, unknown>;
}

export interface CreateMediaSessionInput {
  device_id: string;
  session_type: MediaSessionType;
  requested_tracks: TrackType[];
  expires_in_seconds?: number;
  metadata?: Record<string, unknown>;
}

export interface SignalingIceServer {
  urls: string[];
  username?: string;
  credential?: string;
}

export interface SignalingDescriptor {
  transport: "webrtc";
  signaling_mode: "supabase_realtime";
  session_channel: string;
  offer_role: ParticipantType;
  ice_servers: SignalingIceServer[];
}

export interface CreateMediaSessionData {
  media_session_id: string;
  device_id: string;
  session_type: MediaSessionType;
  status: "creating" | "awaiting_device" | "signaling" | "active";
  requested_tracks: TrackType[];
  transport: "webrtc";
  created_at: string;
  expires_at: string;
  signaling: SignalingDescriptor;
}

export interface GetMediaSessionInput {
  media_session_id: string;
}

export interface MediaParticipant {
  participant_type: ParticipantType;
  status: ParticipantStatus;
  failed_reason?: string | null;
}

export interface MediaTrack {
  track_type: TrackType;
  status: TrackStatus;
  failed_reason?: string | null;
}

export interface GetMediaSessionData {
  media_session_id: string;
  device_id: string;
  session_type: MediaSessionType;
  status: MediaSessionStatus;
  participants: MediaParticipant[];
  tracks: MediaTrack[];
  signaling: SignalingDescriptor;
  failed_reason?: string | null;
  close_reason?: string | null;
}

export interface CloseMediaSessionInput {
  media_session_id: string;
  reason?: string;
}

export interface CloseMediaSessionData {
  media_session_id: string;
  status: "closed";
  closed_at: string;
  close_reason: string;
}

export type ListDevicesResult = ToolResult<ListDevicesData>;
export type ListDeviceCapabilitiesResult = ToolResult<ListDeviceCapabilitiesData>;
export type InvokeDeviceCapabilityResult = ToolResult<InvokeDeviceCapabilityData>;
export type GetArtifactResult = ToolResult<GetArtifactData>;
export type CreateMediaSessionResult = ToolResult<CreateMediaSessionData>;
export type GetMediaSessionResult = ToolResult<GetMediaSessionData>;
export type CloseMediaSessionResult = ToolResult<CloseMediaSessionData>;
