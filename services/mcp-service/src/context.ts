export type AuthMode = "supabase_oauth_remote_mcp";

export interface AuthContext {
  userId: string;
  sessionId: string;
  clientName: string;
  authMode: AuthMode;
  requestId: string;
  issuer: string;
}

export interface ServiceDependencies {
  now(): Date;
}

export interface ToolExecutionContext {
  auth: AuthContext;
  deps: ServiceDependencies;
}
