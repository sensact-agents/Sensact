create table if not exists public.capabilities (
  id uuid primary key default gen_random_uuid(),
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  capability_key text not null,
  category text not null check (category in ('vision', 'voice', 'contacts', 'device', 'action')),
  name text not null,
  version text not null,
  risk_level text not null check (risk_level in ('low', 'moderate', 'high')),
  input_schema jsonb not null,
  output_schema jsonb not null,
  artifact_types text[] not null default '{}'::text[],
  supports_stream boolean not null default false,
  declared_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create unique index if not exists idx_capabilities_device_key
  on public.capabilities (device_id, capability_key);
create index if not exists idx_capabilities_user_category
  on public.capabilities (user_id, category);

create table if not exists public.capability_availability (
  id uuid primary key default gen_random_uuid(),
  capability_id uuid not null references public.capabilities(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  availability text not null check (availability in ('available', 'blocked', 'unavailable')),
  unavailable_reason text,
  updated_at timestamptz not null default now()
);

create unique index if not exists idx_capability_availability_unique
  on public.capability_availability (capability_id);
create index if not exists idx_capability_availability_device
  on public.capability_availability (device_id, availability);

create table if not exists public.capability_versions (
  id uuid primary key default gen_random_uuid(),
  capability_id uuid not null references public.capabilities(id) on delete cascade,
  runtime_version text not null,
  schema_version text not null,
  created_at timestamptz not null default now()
);

create index if not exists idx_capability_versions_capability
  on public.capability_versions (capability_id, created_at desc);
