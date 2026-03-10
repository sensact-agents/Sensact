import type { ToolHandler } from "./base.js";
import { CloseMediaSessionHandler } from "./handlers/close-media-session.js";
import { CreateMediaSessionHandler } from "./handlers/create-media-session.js";
import { GetArtifactHandler } from "./handlers/get-artifact.js";
import { GetMediaSessionHandler } from "./handlers/get-media-session.js";
import { InvokeDeviceCapabilityHandler } from "./handlers/invoke-device-capability.js";
import { ListDeviceCapabilitiesHandler } from "./handlers/list-device-capabilities.js";
import { ListDevicesHandler } from "./handlers/list-devices.js";
import registrationsIndex from "../../../../schemas/mcp/registrations/index.json" with { type: "json" };
import closeMediaSessionTool from "../../../../schemas/mcp/registrations/close_media_session.tool.json" with { type: "json" };
import createMediaSessionTool from "../../../../schemas/mcp/registrations/create_media_session.tool.json" with { type: "json" };
import getArtifactTool from "../../../../schemas/mcp/registrations/get_artifact.tool.json" with { type: "json" };
import getMediaSessionTool from "../../../../schemas/mcp/registrations/get_media_session.tool.json" with { type: "json" };
import invokeDeviceCapabilityTool from "../../../../schemas/mcp/registrations/invoke_device_capability.tool.json" with { type: "json" };
import listDeviceCapabilitiesTool from "../../../../schemas/mcp/registrations/list_device_capabilities.tool.json" with { type: "json" };
import listDevicesTool from "../../../../schemas/mcp/registrations/list_devices.tool.json" with { type: "json" };

export type ToolName =
  | "list_devices"
  | "list_device_capabilities"
  | "invoke_device_capability"
  | "get_artifact"
  | "create_media_session"
  | "get_media_session"
  | "close_media_session";

export interface ToolRegistration {
  name: ToolName;
  title: string;
  description: string;
  inputSchema: { $ref: string };
  outputSchema: { $ref: string };
  annotations: {
    readOnlyHint: boolean;
    idempotentHint: boolean;
    openWorldHint: boolean;
  };
  "x-sensact": {
    phase: string;
    requiresAuth: boolean;
    userScope: string;
    deploymentTarget: "supabase_edge_function";
    authMode: "supabase_oauth_remote_mcp";
    [key: string]: unknown;
  };
}

export interface ToolRegistryEntry {
  registration: ToolRegistration;
  handler: ToolHandler<unknown, unknown>;
}

const registrationMap: Record<ToolName, ToolRegistration> = {
  list_devices: listDevicesTool as ToolRegistration,
  list_device_capabilities: listDeviceCapabilitiesTool as ToolRegistration,
  invoke_device_capability: invokeDeviceCapabilityTool as ToolRegistration,
  get_artifact: getArtifactTool as ToolRegistration,
  create_media_session: createMediaSessionTool as ToolRegistration,
  get_media_session: getMediaSessionTool as ToolRegistration,
  close_media_session: closeMediaSessionTool as ToolRegistration,
};

const handlerMap: Record<ToolName, ToolHandler<unknown, unknown>> = {
  list_devices: new ListDevicesHandler(),
  list_device_capabilities: new ListDeviceCapabilitiesHandler(),
  invoke_device_capability: new InvokeDeviceCapabilityHandler(),
  get_artifact: new GetArtifactHandler(),
  create_media_session: new CreateMediaSessionHandler(),
  get_media_session: new GetMediaSessionHandler(),
  close_media_session: new CloseMediaSessionHandler(),
};

const registry = new Map<ToolName, ToolRegistryEntry>(
  (registrationsIndex.tools as Array<{ name: ToolName }>).map(({ name }) => [
    name,
    {
      registration: registrationMap[name],
      handler: handlerMap[name],
    },
  ]),
);

export function getToolEntry(name: ToolName): ToolRegistryEntry {
  const entry = registry.get(name);
  if (!entry) {
    throw new Error(`Unknown tool registration: ${name}`);
  }

  return entry;
}

export function listToolEntries(): ToolRegistryEntry[] {
  return Array.from(registry.values());
}
