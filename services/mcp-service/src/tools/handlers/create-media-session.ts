import type { ToolExecutionContext } from "../../context.js";
import type {
  CreateMediaSessionData,
  CreateMediaSessionInput,
  CreateMediaSessionResult,
} from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class CreateMediaSessionHandler extends BaseToolHandler<
  CreateMediaSessionInput,
  CreateMediaSessionData
> {
  readonly toolName = "create_media_session";

  override async execute(
    ctx: ToolExecutionContext,
    input: CreateMediaSessionInput,
  ): Promise<CreateMediaSessionResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      device_id: input.device_id,
      session_type: input.session_type,
      next_step: "Wire MediaSessionService to media_sessions and signaling channel creation.",
    });
  }
}
