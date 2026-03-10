import type { ToolExecutionContext } from "../../context.js";
import type { ListDevicesData, ListDevicesInput, ListDevicesResult } from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class ListDevicesHandler extends BaseToolHandler<ListDevicesInput, ListDevicesData> {
  readonly toolName = "list_devices";

  override async execute(ctx: ToolExecutionContext, input: ListDevicesInput): Promise<ListDevicesResult> {
    void input;
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      next_step: "Wire DiscoveryService to devices + latest snapshot query.",
    });
  }
}
