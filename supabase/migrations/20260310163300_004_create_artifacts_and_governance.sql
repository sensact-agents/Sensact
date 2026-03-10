create table if not exists public.artifacts (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id uuid references public.devices(id) on delete set null,
  job_id uuid references public.device_jobs(id) on delete set null,
  artifact_type text not null check (artifact_type in ('image', 'audio', 'video', 'json')),
  storage_bucket text not null,
  storage_path text not null,
  mime_type text not null,
  byte_size bigint,
  checksum text,
  created_at timestamptz not null default now(),
  expires_at timestamptz,
  metadata jsonb not null default '{}'::jsonb
);

create unique index if not exists idx_artifacts_bucket_path_unique
  on public.artifacts (storage_bucket, storage_path);
create index if not exists idx_artifacts_user_created
  on public.artifacts (user_id, created_at desc);
create index if not exists idx_artifacts_job on public.artifacts (job_id);

create table if not exists public.artifact_variants (
  id uuid primary key default gen_random_uuid(),
  artifact_id uuid not null references public.artifacts(id) on delete cascade,
  variant_type text not null,
  storage_path text not null,
  mime_type text not null,
  metadata jsonb not null default '{}'::jsonb
);

create unique index if not exists idx_artifact_variants_unique
  on public.artifact_variants (artifact_id, variant_type);

create table if not exists public.artifact_access_logs (
  id uuid primary key default gen_random_uuid(),
  artifact_id uuid not null references public.artifacts(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  session_id uuid references public.mcp_sessions(id) on delete set null,
  access_type text not null check (access_type in ('signed_url_issued', 'downloaded')),
  created_at timestamptz not null default now()
);

create index if not exists idx_artifact_access_logs_artifact_created
  on public.artifact_access_logs (artifact_id, created_at desc);

create table if not exists public.audit_logs (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id uuid references public.devices(id) on delete set null,
  session_id uuid references public.mcp_sessions(id) on delete set null,
  action_type text not null,
  target_type text not null,
  target_id uuid,
  result text not null,
  metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create index if not exists idx_audit_logs_user_created
  on public.audit_logs (user_id, created_at desc);
create index if not exists idx_audit_logs_target
  on public.audit_logs (target_type, target_id, created_at desc);
