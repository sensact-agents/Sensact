create or replace function public.set_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

create or replace function public.touch_device_last_seen(target_device_id uuid)
returns void
language sql
security definer
set search_path = public
as $$
  update public.devices
  set last_seen_at = now()
  where id = target_device_id;
$$;

create or replace function public.assert_user_matches_device_owner(target_device_id uuid, target_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1
    from public.devices d
    where d.id = target_device_id
      and d.user_id = target_user_id
  );
$$;

drop trigger if exists trg_device_permissions_updated_at on public.device_permissions;
create trigger trg_device_permissions_updated_at
before update on public.device_permissions
for each row
execute function public.set_updated_at();

drop trigger if exists trg_capabilities_updated_at on public.capabilities;
create trigger trg_capabilities_updated_at
before update on public.capabilities
for each row
execute function public.set_updated_at();

drop trigger if exists trg_capability_availability_updated_at on public.capability_availability;
create trigger trg_capability_availability_updated_at
before update on public.capability_availability
for each row
execute function public.set_updated_at();

create or replace view public.device_latest_snapshots as
select distinct on (ds.device_id)
  ds.id,
  ds.device_id,
  ds.user_id,
  ds.online,
  ds.battery_level,
  ds.network_type,
  ds.permission_summary,
  ds.blocked_capabilities,
  ds.current_runtime_state,
  ds.captured_at
from public.device_snapshots ds
order by ds.device_id, ds.captured_at desc;

create or replace view public.device_capability_inventory as
select
  c.id as capability_id,
  c.device_id,
  c.user_id,
  c.capability_key,
  c.category,
  c.name,
  c.version,
  c.risk_level,
  c.input_schema,
  c.output_schema,
  c.artifact_types,
  c.supports_stream,
  ca.availability,
  ca.unavailable_reason,
  ca.updated_at as availability_updated_at
from public.capabilities c
left join public.capability_availability ca on ca.capability_id = c.id;
