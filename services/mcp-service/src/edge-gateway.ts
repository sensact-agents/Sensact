import type { AuthContext, ServiceDependencies, ToolExecutionContext } from "./context.js";
import { listToolEntries } from "./tools/registry.js";

export interface EdgeGatewayOptions {
  serverName: string;
  serverUrl: string;
  oauthIssuer: string;
  deps?: Partial<ServiceDependencies>;
}

const defaultDeps: ServiceDependencies = {
  now: () => new Date(),
};

function buildAuthContext(request: Request, issuer: string, deps: ServiceDependencies): AuthContext {
  const authorization = request.headers.get("authorization");
  const clientName = request.headers.get("x-sensact-client-name") ?? "unknown-client";

  return {
    userId: "oauth-subject-pending-validation",
    sessionId: crypto.randomUUID(),
    clientName,
    authMode: "supabase_oauth_remote_mcp",
    requestId: crypto.randomUUID(),
    issuer,
  };
}

function json(body: unknown, init: ResponseInit = {}): Response {
  return new Response(JSON.stringify(body, null, 2), {
    ...init,
    headers: {
      "content-type": "application/json; charset=utf-8",
      ...(init.headers ?? {}),
    },
  });
}

export function createEdgeGatewayHandler(options: EdgeGatewayOptions) {
  const deps: ServiceDependencies = {
    ...defaultDeps,
    ...options.deps,
  };

  return async (request: Request): Promise<Response> => {
    const url = new URL(request.url);

    if (request.method === "GET") {
      return json({
        server: options.serverName,
        server_url: options.serverUrl,
        deployment_target: "supabase_edge_function",
        auth_mode: "supabase_oauth_remote_mcp",
        oauth_issuer: options.oauthIssuer,
        tools: listToolEntries().map(({ registration }) => ({
          name: registration.name,
          title: registration.title,
          phase: registration["x-sensact"].phase,
        })),
      });
    }

    if (request.method !== "POST") {
      return json(
        {
          ok: false,
          error: {
            code: "method_not_allowed",
            message: `Unsupported method: ${request.method}`,
            details: { path: url.pathname },
          },
        },
        { status: 405 },
      );
    }

    const auth = buildAuthContext(request, options.oauthIssuer, deps);
    const ctx: ToolExecutionContext = { auth, deps };
    void ctx;

    return json(
      {
        ok: false,
        request_id: auth.requestId,
        data: null,
        error: {
          code: "edge_runtime_required",
          message:
            "The runnable MCP gateway is implemented under supabase/functions/mcp for the Supabase Edge runtime.",
          details: {
            server: options.serverName,
            deployment_target: "supabase_edge_function",
            auth_mode: "supabase_oauth_remote_mcp",
            implementation_path: "supabase/functions/mcp",
            has_authorization_header: Boolean(authorizationHeaderPresent(request)),
          },
        },
      },
      { status: 501 },
    );
  };
}

function authorizationHeaderPresent(request: Request): boolean {
  return Boolean(request.headers.get("authorization"));
}
