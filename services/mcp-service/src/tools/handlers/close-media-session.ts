import type { ToolExecutionContext } from "../../context.js";
import type {
  CloseMediaSessionData,
  CloseMediaSessionInput,
  CloseMediaSessionResult,
} from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class CloseMediaSessionHandler extends BaseToolHandler<
  CloseMediaSessionInput,
  CloseMediaSessionData
> {
  readonly toolName = "close_media_session";

  override async execute(
    ctx: ToolExecutionContext,
    input: CloseMediaSessionInput,
  ): Promise<CloseMediaSessionResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      media_session_id: input.media_session_id,
      next_step: "Wire MediaSessionService to session teardown and signaling cleanup.",
    });
  }
}
