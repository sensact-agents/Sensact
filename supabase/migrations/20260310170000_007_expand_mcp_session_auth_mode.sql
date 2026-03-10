alter table public.mcp_sessions
  drop constraint if exists mcp_sessions_auth_mode_check;

alter table public.mcp_sessions
  add constraint mcp_sessions_auth_mode_check
  check (auth_mode in ('supabase_jwt', 'mcp_access_token', 'supabase_oauth_remote_mcp'));
