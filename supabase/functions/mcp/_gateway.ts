import { McpServer } from "npm:@modelcontextprotocol/sdk/server/mcp.js";
import { WebStandardStreamableHTTPServerTransport } from "npm:@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { createClient } from "npm:@supabase/supabase-js@2";
import { z } from "npm:zod/v4";

const corsHeaders = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
  "access-control-allow-headers":
    "authorization, content-type, mcp-protocol-version, mcp-session-id, last-event-id, x-sensact-client-name",
  "access-control-expose-headers": "mcp-protocol-version, mcp-session-id",
};

const protectedResourceMetadataSuffix = "/.well-known/oauth-protected-resource";

const env = {
  supabaseUrl: Deno.env.get("SUPABASE_URL") ?? "",
  supabaseAnonKey: Deno.env.get("SUPABASE_ANON_KEY") ?? "",
  supabaseServiceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "",
  projectRef: Deno.env.get("SUPABASE_PROJECT_REF") ?? "<project-ref>",
};

const requestIdSchema = z.string().min(1);
const errorSchema = z.object({
  code: z.string().min(1),
  message: z.string().min(1),
  details: z.record(z.string(), z.unknown()),
});

const failureEnvelopeSchema = z.object({
  ok: z.literal(false),
  request_id: requestIdSchema,
  data: z.null(),
  error: errorSchema,
});

const deviceSummarySchema = z.object({
  device_id: z.string().uuid(),
  name: z.string().min(1),
  platform: z.enum(["android", "ios", "desktop"]),
  status: z.enum(["active", "offline", "revoked"]),
  online: z.boolean(),
  last_seen_at: z.string().datetime().nullable(),
  permission_summary: z.record(
    z.string(),
    z.enum(["granted", "denied", "restricted", "unknown"]),
  ),
  blocked_capabilities: z.array(z.string()),
});

const capabilitySchema = z.object({
  capability_id: z.string().uuid(),
  capability_key: z.string().min(1),
  category: z.enum(["vision", "voice", "contacts", "device", "action"]),
  name: z.string().min(1),
  risk_level: z.enum(["low", "moderate", "high"]),
  availability: z.enum(["available", "blocked", "unavailable"]),
  supports_stream: z.boolean(),
  input_schema: z.record(z.string(), z.unknown()),
  output_schema: z.record(z.string(), z.unknown()),
  artifact_types: z.array(z.enum(["image", "audio", "video", "json"])),
  unavailable_reason: z.string().nullable(),
});

const artifactDescriptorSchema = z.object({
  artifact_id: z.string().uuid(),
  artifact_type: z.enum(["image", "audio", "video", "json"]),
  mime_type: z.string().min(1),
});

const signedAccessSchema = z.object({
  type: z.literal("signed_url"),
  url: z.string().url(),
  expires_at: z.string().datetime(),
});

const listDevicesOutputSchema = z.union([
  z.object({
    ok: z.literal(true),
    request_id: requestIdSchema,
    data: z.object({
      devices: z.array(deviceSummarySchema),
    }),
    error: z.null(),
  }),
  failureEnvelopeSchema,
]);

const listCapabilitiesOutputSchema = z.union([
  z.object({
    ok: z.literal(true),
    request_id: requestIdSchema,
    data: z.object({
      device_id: z.string().uuid(),
      capabilities: z.array(capabilitySchema),
    }),
    error: z.null(),
  }),
  failureEnvelopeSchema,
]);

const invokeOutputSchema = z.union([
  z.object({
    ok: z.literal(true),
    request_id: requestIdSchema,
    data: z.object({
      job_id: z.string().uuid(),
      device_id: z.string().uuid(),
      capability: z.string().min(1),
      status: z.literal("succeeded"),
      result_type: z.enum(["structured", "artifact", "mixed"]),
      structured_result: z.record(z.string(), z.unknown()).nullable(),
      artifacts: z.array(artifactDescriptorSchema),
      summary: z.string().min(1),
    }),
    error: z.null(),
  }),
  failureEnvelopeSchema,
]);

const getArtifactOutputSchema = z.union([
  z.object({
    ok: z.literal(true),
    request_id: requestIdSchema,
    data: z.object({
      artifact_id: z.string().uuid(),
      artifact_type: z.enum(["image", "audio", "video", "json"]),
      mime_type: z.string().min(1),
      byte_size: z.number().int().nonnegative().nullable(),
      created_at: z.string().datetime(),
      access: signedAccessSchema,
      metadata: z.record(z.string(), z.unknown()),
    }),
    error: z.null(),
  }),
  failureEnvelopeSchema,
]);

type SuccessEnvelope<T> = {
  ok: true;
  request_id: string;
  data: T;
  error: null;
};

type FailureEnvelope = {
  ok: false;
  request_id: string;
  data: null;
  error: {
    code: string;
    message: string;
    details: Record<string, unknown>;
  };
};

type Envelope<T> = SuccessEnvelope<T> | FailureEnvelope;

interface AuthenticatedContext {
  userId: string;
  requestId: string;
  clientName: string;
  accessToken: string;
  adminClient: ReturnType<typeof createClient>;
}

interface DeviceRow {
  id: string;
  device_name: string;
  platform: "android" | "ios" | "desktop";
  status: "active" | "offline" | "revoked";
  last_seen_at: string | null;
}

interface LatestSnapshotRow {
  device_id: string;
  online: boolean;
  permission_summary: Record<string, "granted" | "denied" | "restricted" | "unknown"> | null;
  blocked_capabilities: string[] | null;
}

interface CapabilityInventoryRow {
  capability_id: string;
  capability_key: string;
  category: "vision" | "voice" | "contacts" | "device" | "action";
  name: string;
  risk_level: "low" | "moderate" | "high";
  availability: "available" | "blocked" | "unavailable" | null;
  supports_stream: boolean;
  input_schema: Record<string, unknown>;
  output_schema: Record<string, unknown>;
  artifact_types: Array<"image" | "audio" | "video" | "json"> | null;
  unavailable_reason: string | null;
}

interface ArtifactRow {
  id: string;
  artifact_type: "image" | "audio" | "video" | "json";
  storage_bucket: string;
  storage_path: string;
  mime_type: string;
  byte_size: number | null;
  created_at: string;
  expires_at: string | null;
  metadata: Record<string, unknown> | null;
  device_id: string | null;
  job_id: string | null;
}

function requireEnv(name: keyof typeof env): string {
  const value = env[name];
  if (!value) {
    throw new Error(`Missing required env: ${name}`);
  }

  return value;
}

function buildAdminClient() {
  return createClient(requireEnv("supabaseUrl"), requireEnv("supabaseServiceRoleKey"), {
    auth: {
      autoRefreshToken: false,
      persistSession: false,
    },
  });
}

function buildAuthClient() {
  return createClient(requireEnv("supabaseUrl"), requireEnv("supabaseAnonKey"), {
    auth: {
      autoRefreshToken: false,
      persistSession: false,
    },
  });
}

function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body, null, 2), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      ...corsHeaders,
      ...extraHeaders,
    },
  });
}

function escapeHeaderValue(value: string): string {
  return value.replaceAll("\\", "\\\\").replaceAll("\"", "\\\"");
}

function buildAuthorizationServerUrl(): string {
  const authUrl = new URL("/auth/v1", requireEnv("supabaseUrl"));
  return authUrl.toString().replace(/\/$/, "");
}

function getPublicOrigin(request: Request): string {
  const url = new URL(request.url);
  const forwardedHost = request.headers.get("x-forwarded-host") ?? url.host;
  const forwardedProto = request.headers.get("x-forwarded-proto")
    ?? (forwardedHost.endsWith(".supabase.co") ? "https" : url.protocol.replace(":", ""));

  return `${forwardedProto}://${forwardedHost}`;
}

function getFunctionBaseUrl(request: Request): string {
  const url = new URL(request.url);
  let pathname = url.pathname.replace(/\/+$/, "");
  if (!pathname) {
    pathname = "/";
  }

  if (pathname.endsWith(protectedResourceMetadataSuffix)) {
    pathname = pathname.slice(0, -protectedResourceMetadataSuffix.length) || "/";
  }

  if (!pathname.startsWith("/functions/v1/")) {
    pathname = `/functions/v1${pathname}`;
  }

  return `${getPublicOrigin(request)}${pathname}`;
}

function getProtectedResourceMetadataUrl(request: Request): string {
  return `${getFunctionBaseUrl(request)}${protectedResourceMetadataSuffix}`;
}

function buildProtectedResourceMetadata(request: Request) {
  return {
    resource: getFunctionBaseUrl(request),
    authorization_servers: [buildAuthorizationServerUrl()],
    bearer_methods_supported: ["header"],
    resource_name: "Sensact MCP Server",
  };
}

function buildWwwAuthenticateHeader(
  request: Request,
  errorCode?: string,
  errorDescription?: string,
): string {
  const fields: Array<[string, string]> = [
    ["realm", "Sensact MCP Server"],
    ["resource_metadata", getProtectedResourceMetadataUrl(request)],
  ];

  if (errorCode) {
    fields.push(["error", errorCode]);
  }

  if (errorDescription) {
    fields.push(["error_description", errorDescription]);
  }

  return `Bearer ${fields.map(([key, value]) => `${key}="${escapeHeaderValue(value)}"`).join(", ")}`;
}

function isProtectedResourceMetadataRequest(request: Request): boolean {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return false;
  }

  const pathname = new URL(request.url).pathname.replace(/\/+$/, "");
  return pathname.endsWith(protectedResourceMetadataSuffix);
}

function extractBearerToken(request: Request): string | null {
  const authorization = request.headers.get("authorization");
  if (!authorization?.toLowerCase().startsWith("bearer ")) {
    return null;
  }

  return authorization.slice("bearer ".length).trim();
}

async function authenticateRequest(request: Request): Promise<AuthenticatedContext> {
  const accessToken = extractBearerToken(request);
  if (!accessToken) {
    throw new HttpError(401, "auth_invalid", "Missing Bearer token.", {});
  }

  const authClient = buildAuthClient();
  const { data, error } = await authClient.auth.getUser(accessToken);
  if (error || !data.user) {
    throw new HttpError(401, "auth_invalid", "Unable to validate Supabase OAuth token.", {
      auth_error: error?.message ?? null,
    });
  }

  return {
    userId: data.user.id,
    requestId: crypto.randomUUID(),
    clientName: request.headers.get("x-sensact-client-name") ?? "remote-mcp-client",
    accessToken,
    adminClient: buildAdminClient(),
  };
}

function successEnvelope<T>(requestId: string, data: T): SuccessEnvelope<T> {
  return {
    ok: true,
    request_id: requestId,
    data,
    error: null,
  };
}

function failureEnvelope(
  requestId: string,
  code: string,
  message: string,
  details: Record<string, unknown> = {},
): FailureEnvelope {
  return {
    ok: false,
    request_id: requestId,
    data: null,
    error: {
      code,
      message,
      details,
    },
  };
}

async function writeAuditLog(
  ctx: AuthenticatedContext,
  actionType: string,
  targetType: string,
  targetId: string | null,
  result: string,
  metadata: Record<string, unknown>,
): Promise<void> {
  const payload = {
    user_id: ctx.userId,
    device_id: targetType === "device" ? targetId : null,
    session_id: null,
    action_type: actionType,
    target_type: targetType,
    target_id: targetId,
    result,
    metadata,
  };

  await ctx.adminClient.from("audit_logs").insert(payload);
}

async function listDevices(
  ctx: AuthenticatedContext,
  includeOffline: boolean,
): Promise<Envelope<{ devices: Array<Record<string, unknown>> }>> {
  const { data: devices, error: devicesError } = await ctx.adminClient
    .from("devices")
    .select("id, device_name, platform, status, last_seen_at")
    .eq("user_id", ctx.userId)
    .neq("status", "revoked")
    .order("last_seen_at", { ascending: false, nullsFirst: false });

  if (devicesError) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to query devices.", {
      db_error: devicesError.message,
    });
  }

  const typedDevices = (devices ?? []) as DeviceRow[];
  const deviceIds = typedDevices.map((device) => device.id);

  const latestSnapshots = deviceIds.length === 0
    ? []
    : await ctx.adminClient
        .from("device_latest_snapshots")
        .select("device_id, online, permission_summary, blocked_capabilities")
        .in("device_id", deviceIds);

  if (deviceIds.length > 0 && latestSnapshots.error) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to query device snapshots.", {
      db_error: latestSnapshots.error.message,
    });
  }

  const snapshotMap = new Map(
    (((latestSnapshots.data ?? []) as LatestSnapshotRow[])).map((snapshot) => [snapshot.device_id, snapshot]),
  );

  const merged = typedDevices
    .map((device) => {
      const snapshot = snapshotMap.get(device.id);
      const online = snapshot?.online ?? false;

      return {
        device_id: device.id,
        name: device.device_name,
        platform: device.platform,
        status: device.status,
        online,
        last_seen_at: device.last_seen_at,
        permission_summary: snapshot?.permission_summary ?? {},
        blocked_capabilities: snapshot?.blocked_capabilities ?? [],
      };
    })
    .filter((device) => includeOffline || device.online);

  await writeAuditLog(ctx, "list_devices", "device_collection", null, "success", {
    include_offline: includeOffline,
    count: merged.length,
  });

  return successEnvelope(ctx.requestId, { devices: merged });
}

async function listDeviceCapabilities(
  ctx: AuthenticatedContext,
  deviceId: string,
): Promise<Envelope<{ device_id: string; capabilities: Array<Record<string, unknown>> }>> {
  const { data: device, error: deviceError } = await ctx.adminClient
    .from("devices")
    .select("id")
    .eq("id", deviceId)
    .eq("user_id", ctx.userId)
    .maybeSingle();

  if (deviceError) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to verify device ownership.", {
      db_error: deviceError.message,
    });
  }

  if (!device) {
    return failureEnvelope(ctx.requestId, "device_not_found", "Device not found for current user.", {
      device_id: deviceId,
    });
  }

  const { data, error } = await ctx.adminClient
    .from("device_capability_inventory")
    .select(
      "capability_id, capability_key, category, name, risk_level, availability, supports_stream, input_schema, output_schema, artifact_types, unavailable_reason",
    )
    .eq("user_id", ctx.userId)
    .eq("device_id", deviceId)
    .order("category")
    .order("name");

  if (error) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to query device capabilities.", {
      db_error: error.message,
    });
  }

  const capabilities = ((data ?? []) as CapabilityInventoryRow[]).map((row) => ({
    capability_id: row.capability_id,
    capability_key: row.capability_key,
    category: row.category,
    name: row.name,
    risk_level: row.risk_level,
    availability: row.availability ?? "unavailable",
    supports_stream: row.supports_stream,
    input_schema: row.input_schema,
    output_schema: row.output_schema,
    artifact_types: row.artifact_types ?? [],
    unavailable_reason: row.unavailable_reason,
  }));

  await writeAuditLog(ctx, "list_device_capabilities", "device", deviceId, "success", {
    count: capabilities.length,
  });

  return successEnvelope(ctx.requestId, {
    device_id: deviceId,
    capabilities,
  });
}

async function invokeDeviceCapability(
  ctx: AuthenticatedContext,
  deviceId: string,
  capabilityKey: string,
  input: Record<string, unknown>,
  idempotencyKey?: string,
): Promise<
  Envelope<{
    job_id: string;
    device_id: string;
    capability: string;
    status: "succeeded";
    result_type: "structured" | "artifact" | "mixed";
    structured_result: Record<string, unknown> | null;
    artifacts: Array<Record<string, unknown>>;
    summary: string;
  }>
> {
  const [{ data: device, error: deviceError }, { data: capability, error: capabilityError }] = await Promise.all([
    ctx.adminClient
      .from("devices")
      .select("id, status")
      .eq("id", deviceId)
      .eq("user_id", ctx.userId)
      .maybeSingle(),
    ctx.adminClient
      .from("device_capability_inventory")
      .select(
        "capability_id, capability_key, availability, unavailable_reason, risk_level, name",
      )
      .eq("user_id", ctx.userId)
      .eq("device_id", deviceId)
      .eq("capability_key", capabilityKey)
      .maybeSingle(),
  ]);

  if (deviceError || capabilityError) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to resolve invocation target.", {
      device_error: deviceError?.message ?? null,
      capability_error: capabilityError?.message ?? null,
    });
  }

  if (!device) {
    return failureEnvelope(ctx.requestId, "device_not_found", "Device not found for current user.", {
      device_id: deviceId,
    });
  }

  if (!capability) {
    return failureEnvelope(ctx.requestId, "capability_unavailable", "Capability not found on target device.", {
      device_id: deviceId,
      capability: capabilityKey,
    });
  }

  if (capability.availability !== "available") {
    return failureEnvelope(ctx.requestId, "capability_unavailable", "Capability is not currently available.", {
      device_id: deviceId,
      capability: capabilityKey,
      availability: capability.availability,
      unavailable_reason: capability.unavailable_reason,
    });
  }

  const { data: latestSnapshot } = await ctx.adminClient
    .from("device_latest_snapshots")
    .select("online")
    .eq("device_id", deviceId)
    .maybeSingle();

  if (latestSnapshot && !latestSnapshot.online) {
    return failureEnvelope(ctx.requestId, "device_offline", "Target device is offline.", {
      device_id: deviceId,
    });
  }

  const timeoutAt = new Date(Date.now() + 30_000).toISOString();

  const { data: job, error: jobError } = await ctx.adminClient
    .from("device_jobs")
    .insert({
      user_id: ctx.userId,
      device_id: deviceId,
      capability_id: capability.capability_id,
      capability_key: capabilityKey,
      mode: "request",
      status: "queued",
      requested_by_session_id: null,
      input_payload: {
        input,
        idempotency_key: idempotencyKey ?? null,
        request_id: ctx.requestId,
        client_name: ctx.clientName,
      },
      timeout_at: timeoutAt,
    })
    .select("id")
    .single();

  if (jobError || !job) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to create device job.", {
      db_error: jobError?.message ?? null,
    });
  }

  await ctx.adminClient.from("job_events").insert({
    job_id: job.id,
    device_id: deviceId,
    event_type: "job_created",
    payload: {
      request_id: ctx.requestId,
      client_name: ctx.clientName,
    },
  });

  await writeAuditLog(ctx, "invoke_device_capability", "device", deviceId, "queued", {
    job_id: job.id,
    capability: capabilityKey,
  });

  const deadline = Date.now() + 8_000;
  while (Date.now() < deadline) {
    const { data: result, error: resultError } = await ctx.adminClient
      .from("job_results")
      .select("result_type, structured_payload, summary_text, completed_at")
      .eq("job_id", job.id)
      .eq("user_id", ctx.userId)
      .maybeSingle();

    if (resultError) {
      return failureEnvelope(ctx.requestId, "internal_error", "Failed to read job result.", {
        db_error: resultError.message,
        job_id: job.id,
      });
    }

    if (result) {
      const { data: artifacts, error: artifactsError } = await ctx.adminClient
        .from("artifacts")
        .select("id, artifact_type, mime_type")
        .eq("job_id", job.id)
        .eq("user_id", ctx.userId)
        .order("created_at", { ascending: true });

      if (artifactsError) {
        return failureEnvelope(ctx.requestId, "internal_error", "Failed to read job artifacts.", {
          db_error: artifactsError.message,
          job_id: job.id,
        });
      }

      await writeAuditLog(ctx, "invoke_device_capability", "device", deviceId, "success", {
        job_id: job.id,
        capability: capabilityKey,
      });

      return successEnvelope(ctx.requestId, {
        job_id: job.id,
        device_id: deviceId,
        capability: capabilityKey,
        status: "succeeded",
        result_type: result.result_type,
        structured_result: (result.structured_payload ?? null) as Record<string, unknown> | null,
        artifacts: ((artifacts ?? []) as Array<{ id: string; artifact_type: string; mime_type: string }>).map(
          (artifact) => ({
            artifact_id: artifact.id,
            artifact_type: artifact.artifact_type,
            mime_type: artifact.mime_type,
          }),
        ),
        summary: result.summary_text ?? "Capability completed successfully.",
      });
    }

    await sleep(500);
  }

  return failureEnvelope(ctx.requestId, "job_timeout", "Timed out waiting for device job result.", {
    job_id: job.id,
    device_id: deviceId,
    capability: capabilityKey,
  });
}

async function getArtifact(
  ctx: AuthenticatedContext,
  artifactId: string,
): Promise<
  Envelope<{
    artifact_id: string;
    artifact_type: "image" | "audio" | "video" | "json";
    mime_type: string;
    byte_size: number | null;
    created_at: string;
    access: {
      type: "signed_url";
      url: string;
      expires_at: string;
    };
    metadata: Record<string, unknown>;
  }>
> {
  const { data: artifact, error } = await ctx.adminClient
    .from("artifacts")
    .select("id, artifact_type, storage_bucket, storage_path, mime_type, byte_size, created_at, expires_at, metadata, device_id, job_id")
    .eq("id", artifactId)
    .eq("user_id", ctx.userId)
    .maybeSingle();

  if (error) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to query artifact.", {
      db_error: error.message,
    });
  }

  if (!artifact) {
    return failureEnvelope(ctx.requestId, "artifact_not_found", "Artifact not found for current user.", {
      artifact_id: artifactId,
    });
  }

  const typedArtifact = artifact as ArtifactRow;
  if (typedArtifact.expires_at && Date.parse(typedArtifact.expires_at) <= Date.now()) {
    return failureEnvelope(ctx.requestId, "artifact_expired", "Artifact has expired.", {
      artifact_id: artifactId,
      expires_at: typedArtifact.expires_at,
    });
  }

  const ttlSeconds = 300;
  const { data: signedUrl, error: signedUrlError } = await ctx.adminClient.storage
    .from(typedArtifact.storage_bucket)
    .createSignedUrl(typedArtifact.storage_path, ttlSeconds);

  if (signedUrlError || !signedUrl?.signedUrl) {
    return failureEnvelope(ctx.requestId, "internal_error", "Failed to create signed artifact URL.", {
      storage_error: signedUrlError?.message ?? null,
      artifact_id: artifactId,
    });
  }

  await ctx.adminClient.from("artifact_access_logs").insert({
    artifact_id: artifactId,
    user_id: ctx.userId,
    session_id: null,
    access_type: "signed_url_issued",
  });

  await writeAuditLog(ctx, "get_artifact", "artifact", artifactId, "success", {
    device_id: typedArtifact.device_id,
    job_id: typedArtifact.job_id,
  });

  return successEnvelope(ctx.requestId, {
    artifact_id: typedArtifact.id,
    artifact_type: typedArtifact.artifact_type,
    mime_type: typedArtifact.mime_type,
    byte_size: typedArtifact.byte_size,
    created_at: typedArtifact.created_at,
    access: {
      type: "signed_url",
      url: signedUrl.signedUrl,
      expires_at: new Date(Date.now() + ttlSeconds * 1000).toISOString(),
    },
    metadata: typedArtifact.metadata ?? {},
  });
}

function buildServer(ctx: AuthenticatedContext): McpServer {
  const server = new McpServer(
    {
      name: "Sensact MCP Server",
      version: "0.2.0",
    },
    {
      capabilities: {
        logging: {},
      },
      instructions:
        "Use this server to list the authenticated user's devices, inspect device capabilities, invoke one-shot capabilities, and fetch artifacts.",
    },
  );

  server.registerTool(
    "list_devices",
    {
      title: "List Devices",
      description: "List devices visible to the authenticated user.",
      inputSchema: z.object({
        include_offline: z.boolean().default(false),
      }),
      _meta: {
        "x-sensact-phase": "v1",
        "x-sensact-deployment-target": "supabase_edge_function",
      },
    },
    async ({ include_offline }) => {
      const result = await listDevices(ctx, include_offline);
      return {
        content: [{ type: "text", text: JSON.stringify(result, null, 2) }],
        structuredContent: result,
      };
    },
  );

  server.registerTool(
    "list_device_capabilities",
    {
      title: "List Device Capabilities",
      description: "List capability inventory for one device owned by the authenticated user.",
      inputSchema: z.object({
        device_id: z.string().uuid(),
      }),
    },
    async ({ device_id }) => {
      const result = await listDeviceCapabilities(ctx, device_id);
      return {
        content: [{ type: "text", text: JSON.stringify(result, null, 2) }],
        structuredContent: result,
      };
    },
  );

  server.registerTool(
    "invoke_device_capability",
    {
      title: "Invoke Device Capability",
      description: "Invoke one capability on one owned device.",
      inputSchema: z.object({
        device_id: z.string().uuid(),
        capability: z.string().min(1),
        input: z.record(z.string(), z.unknown()),
        idempotency_key: z.string().min(1).optional(),
      }),
    },
    async ({ device_id, capability, input, idempotency_key }) => {
      const result = await invokeDeviceCapability(ctx, device_id, capability, input, idempotency_key);
      return {
        content: [{ type: "text", text: JSON.stringify(result, null, 2) }],
        structuredContent: result,
      };
    },
  );

  server.registerTool(
    "get_artifact",
    {
      title: "Get Artifact",
      description: "Resolve one artifact into metadata and a short-lived signed URL.",
      inputSchema: z.object({
        artifact_id: z.string().uuid(),
      }),
    },
    async ({ artifact_id }) => {
      const result = await getArtifact(ctx, artifact_id);
      return {
        content: [{ type: "text", text: JSON.stringify(result, null, 2) }],
        structuredContent: result,
      };
    },
  );

  return server;
}

export async function serveMcpRequest(request: Request): Promise<Response> {
  if (request.method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: corsHeaders,
    });
  }

  if (isProtectedResourceMetadataRequest(request)) {
    const metadata = buildProtectedResourceMetadata(request);
    if (request.method === "HEAD") {
      return new Response(null, {
        status: 200,
        headers: {
          "content-type": "application/json; charset=utf-8",
          "cache-control": "public, max-age=300",
          ...corsHeaders,
        },
      });
    }

    return jsonResponse(metadata, 200, {
      "cache-control": "public, max-age=300",
    });
  }

  let ctx: AuthenticatedContext;
  try {
    ctx = await authenticateRequest(request);
  } catch (error) {
    if (error instanceof HttpError) {
      return jsonResponse(
        failureEnvelope(crypto.randomUUID(), error.code, error.message, error.details),
        error.status,
        error.status === 401
          ? {
              "www-authenticate": buildWwwAuthenticateHeader(request, "invalid_token", error.message),
            }
          : {},
      );
    }

    return jsonResponse(
      failureEnvelope(crypto.randomUUID(), "internal_error", "Unexpected authentication failure.", {
        error: error instanceof Error ? error.message : String(error),
      }),
      500,
    );
  }

  try {
    const transport = new WebStandardStreamableHTTPServerTransport({
      sessionIdGenerator: undefined,
      enableJsonResponse: true,
    });

    const server = buildServer(ctx);
    await server.connect(transport);
    const response = await transport.handleRequest(request);
    await transport.close();
    await server.close();

    const headers = new Headers(response.headers);
    for (const [key, value] of Object.entries(corsHeaders)) {
      headers.set(key, value);
    }

    return new Response(response.body, {
      status: response.status,
      statusText: response.statusText,
      headers,
    });
  } catch (error) {
    await writeAuditLog(ctx, "mcp_transport", "gateway", null, "failure", {
      error: error instanceof Error ? error.message : String(error),
    }).catch(() => undefined);

    return jsonResponse(
      failureEnvelope(ctx.requestId, "internal_error", "Failed to handle MCP request.", {
        error: error instanceof Error ? error.message : String(error),
      }),
      500,
    );
  }
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly details: Record<string, unknown>,
  ) {
    super(message);
  }
}
