import type { ToolExecutionContext } from "../../context.js";
import type {
  InvokeDeviceCapabilityData,
  InvokeDeviceCapabilityInput,
  InvokeDeviceCapabilityResult,
} from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class InvokeDeviceCapabilityHandler extends BaseToolHandler<
  InvokeDeviceCapabilityInput,
  InvokeDeviceCapabilityData
> {
  readonly toolName = "invoke_device_capability";

  override async execute(
    ctx: ToolExecutionContext,
    input: InvokeDeviceCapabilityInput,
  ): Promise<InvokeDeviceCapabilityResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      device_id: input.device_id,
      capability: input.capability,
      next_step: "Wire ExecutionService to device_jobs, realtime dispatch, and job_results.",
    });
  }
}
