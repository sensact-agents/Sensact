create extension if not exists pgcrypto with schema extensions;

create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  platform text not null check (platform in ('android', 'ios', 'desktop')),
  platform_version text,
  app_version text,
  device_name text not null,
  device_model text,
  runtime_version text,
  status text not null default 'active' check (status in ('active', 'offline', 'revoked')),
  registered_at timestamptz not null default now(),
  last_seen_at timestamptz,
  metadata jsonb not null default '{}'::jsonb
);

create index if not exists idx_devices_user_last_seen on public.devices (user_id, last_seen_at desc);
create index if not exists idx_devices_user_status on public.devices (user_id, status);

create table if not exists public.device_snapshots (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  online boolean not null default false,
  battery_level integer,
  network_type text,
  permission_summary jsonb not null default '{}'::jsonb,
  blocked_capabilities text[] not null default '{}'::text[],
  current_runtime_state text,
  captured_at timestamptz not null default now()
);

create index if not exists idx_device_snapshots_device_captured
  on public.device_snapshots (device_id, captured_at desc);
create index if not exists idx_device_snapshots_user_captured
  on public.device_snapshots (user_id, captured_at desc);

create table if not exists public.device_presence (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  presence_type text not null check (presence_type in ('online', 'heartbeat', 'offline')),
  payload jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create index if not exists idx_device_presence_device_created
  on public.device_presence (device_id, created_at desc);

create table if not exists public.device_permissions (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  permission_name text not null,
  status text not null check (status in ('granted', 'denied', 'restricted', 'unknown')),
  reason text,
  updated_at timestamptz not null default now()
);

create unique index if not exists idx_device_permissions_unique
  on public.device_permissions (device_id, permission_name);
