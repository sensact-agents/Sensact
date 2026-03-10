import type { ToolExecutionContext } from "../../context.js";
import type {
  ListDeviceCapabilitiesData,
  ListDeviceCapabilitiesInput,
  ListDeviceCapabilitiesResult,
} from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class ListDeviceCapabilitiesHandler extends BaseToolHandler<
  ListDeviceCapabilitiesInput,
  ListDeviceCapabilitiesData
> {
  readonly toolName = "list_device_capabilities";

  override async execute(
    ctx: ToolExecutionContext,
    input: ListDeviceCapabilitiesInput,
  ): Promise<ListDeviceCapabilitiesResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      device_id: input.device_id,
      next_step: "Wire DiscoveryService to capabilities + capability_availability query.",
    });
  }
}
