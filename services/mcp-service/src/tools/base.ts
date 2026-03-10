import type { ToolExecutionContext } from "../context.js";
import type { FailureEnvelope, ToolResult } from "../types.js";

export interface ToolHandler<TInput, TData> {
  readonly toolName: string;
  execute(ctx: ToolExecutionContext, input: TInput): Promise<ToolResult<TData>>;
}

export abstract class BaseToolHandler<TInput, TData> implements ToolHandler<TInput, TData> {
  abstract readonly toolName: string;

  abstract execute(ctx: ToolExecutionContext, input: TInput): Promise<ToolResult<TData>>;

  protected notImplemented(ctx: ToolExecutionContext, details: Record<string, unknown> = {}): FailureEnvelope {
    return {
      ok: false,
      request_id: ctx.auth.requestId,
      data: null,
      error: {
        code: "not_implemented",
        message: `${this.toolName} is registered but not implemented yet.`,
        details,
      },
    };
  }
}
