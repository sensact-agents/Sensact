import type { ToolExecutionContext } from "../../context.js";
import type {
  GetMediaSessionData,
  GetMediaSessionInput,
  GetMediaSessionResult,
} from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class GetMediaSessionHandler extends BaseToolHandler<GetMediaSessionInput, GetMediaSessionData> {
  readonly toolName = "get_media_session";

  override async execute(
    ctx: ToolExecutionContext,
    input: GetMediaSessionInput,
  ): Promise<GetMediaSessionResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      media_session_id: input.media_session_id,
      next_step: "Wire MediaSessionService to participants, tracks, and signaling state reads.",
    });
  }
}
