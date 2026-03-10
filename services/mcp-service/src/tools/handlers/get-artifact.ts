import type { ToolExecutionContext } from "../../context.js";
import type { GetArtifactData, GetArtifactInput, GetArtifactResult } from "../../types.js";
import { BaseToolHandler } from "../base.js";

export class GetArtifactHandler extends BaseToolHandler<GetArtifactInput, GetArtifactData> {
  readonly toolName = "get_artifact";

  override async execute(ctx: ToolExecutionContext, input: GetArtifactInput): Promise<GetArtifactResult> {
    return this.notImplemented(ctx, {
      user_id: ctx.auth.userId,
      artifact_id: input.artifact_id,
      next_step: "Wire ArtifactAccessService to artifacts table and signed URL issuance.",
    });
  }
}
