create table if not exists public.user_sessions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  session_type text not null check (session_type in ('device', 'llm_client')),
  client_name text,
  last_seen_at timestamptz not null default now(),
  expires_at timestamptz,
  metadata jsonb not null default '{}'::jsonb
);

create index if not exists idx_user_sessions_user_last_seen
  on public.user_sessions (user_id, last_seen_at desc);

create table if not exists public.mcp_sessions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  client_name text,
  auth_mode text not null check (auth_mode in ('supabase_jwt', 'mcp_access_token')),
  opened_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now(),
  closed_at timestamptz,
  status text not null default 'open' check (status in ('open', 'closed', 'expired')),
  metadata jsonb not null default '{}'::jsonb
);

create index if not exists idx_mcp_sessions_user_opened
  on public.mcp_sessions (user_id, opened_at desc);

create table if not exists public.device_jobs (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete restrict,
  capability_id uuid references public.capabilities(id) on delete set null,
  capability_key text not null,
  mode text not null default 'request' check (mode in ('request', 'session', 'stream')),
  status text not null default 'queued'
    check (status in ('queued', 'dispatched', 'running', 'succeeded', 'failed', 'cancelled')),
  requested_by_session_id uuid references public.mcp_sessions(id) on delete set null,
  input_payload jsonb not null default '{}'::jsonb,
  priority integer not null default 3,
  created_at timestamptz not null default now(),
  started_at timestamptz,
  completed_at timestamptz,
  timeout_at timestamptz
);

create index if not exists idx_device_jobs_device_status_created
  on public.device_jobs (device_id, status, created_at desc);
create index if not exists idx_device_jobs_user_created
  on public.device_jobs (user_id, created_at desc);
create index if not exists idx_device_jobs_session_created
  on public.device_jobs (requested_by_session_id, created_at desc);

create table if not exists public.job_attempts (
  id uuid primary key default gen_random_uuid(),
  job_id uuid not null references public.device_jobs(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  attempt_no integer not null,
  started_at timestamptz not null default now(),
  finished_at timestamptz,
  status text not null check (status in ('running', 'succeeded', 'failed')),
  error_code text,
  error_message text
);

create unique index if not exists idx_job_attempts_unique_attempt
  on public.job_attempts (job_id, attempt_no);
create index if not exists idx_job_attempts_job_started
  on public.job_attempts (job_id, started_at desc);

create table if not exists public.job_events (
  id uuid primary key default gen_random_uuid(),
  job_id uuid not null references public.device_jobs(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  event_type text not null,
  payload jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create index if not exists idx_job_events_job_created
  on public.job_events (job_id, created_at desc);

create table if not exists public.job_results (
  id uuid primary key default gen_random_uuid(),
  job_id uuid not null references public.device_jobs(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  result_type text not null check (result_type in ('structured', 'artifact', 'mixed')),
  structured_payload jsonb,
  summary_text text,
  completed_at timestamptz not null default now()
);

create unique index if not exists idx_job_results_job_unique on public.job_results (job_id);
