insert into storage.buckets (id, name, public)
values
  ('sensact-images', 'sensact-images', false),
  ('sensact-audio', 'sensact-audio', false),
  ('sensact-video', 'sensact-video', false)
on conflict (id) do nothing;

alter table public.devices enable row level security;
alter table public.device_snapshots enable row level security;
alter table public.device_presence enable row level security;
alter table public.device_permissions enable row level security;
alter table public.user_sessions enable row level security;
alter table public.mcp_sessions enable row level security;
alter table public.capabilities enable row level security;
alter table public.capability_availability enable row level security;
alter table public.capability_versions enable row level security;
alter table public.device_jobs enable row level security;
alter table public.job_attempts enable row level security;
alter table public.job_events enable row level security;
alter table public.job_results enable row level security;
alter table public.artifacts enable row level security;
alter table public.artifact_variants enable row level security;
alter table public.artifact_access_logs enable row level security;
alter table public.audit_logs enable row level security;

create policy devices_select_own on public.devices
for select to authenticated
using (user_id = auth.uid());

create policy devices_insert_own on public.devices
for insert to authenticated
with check (user_id = auth.uid());

create policy devices_update_own on public.devices
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy device_snapshots_select_own on public.device_snapshots
for select to authenticated
using (user_id = auth.uid());

create policy device_snapshots_insert_own on public.device_snapshots
for insert to authenticated
with check (user_id = auth.uid());

create policy device_snapshots_update_own on public.device_snapshots
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy device_presence_select_own on public.device_presence
for select to authenticated
using (user_id = auth.uid());

create policy device_presence_insert_own on public.device_presence
for insert to authenticated
with check (user_id = auth.uid());

create policy device_permissions_select_own on public.device_permissions
for select to authenticated
using (user_id = auth.uid());

create policy device_permissions_insert_own on public.device_permissions
for insert to authenticated
with check (user_id = auth.uid());

create policy device_permissions_update_own on public.device_permissions
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy user_sessions_select_own on public.user_sessions
for select to authenticated
using (user_id = auth.uid());

create policy user_sessions_insert_own on public.user_sessions
for insert to authenticated
with check (user_id = auth.uid());

create policy user_sessions_update_own on public.user_sessions
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy mcp_sessions_select_own on public.mcp_sessions
for select to authenticated
using (user_id = auth.uid());

create policy capabilities_select_own on public.capabilities
for select to authenticated
using (user_id = auth.uid());

create policy capabilities_insert_own on public.capabilities
for insert to authenticated
with check (user_id = auth.uid());

create policy capabilities_update_own on public.capabilities
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy capability_availability_select_own on public.capability_availability
for select to authenticated
using (user_id = auth.uid());

create policy capability_availability_insert_own on public.capability_availability
for insert to authenticated
with check (user_id = auth.uid());

create policy capability_availability_update_own on public.capability_availability
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy capability_versions_select_own on public.capability_versions
for select to authenticated
using (
  exists (
    select 1
    from public.capabilities c
    where c.id = capability_id
      and c.user_id = auth.uid()
  )
);

create policy device_jobs_select_own on public.device_jobs
for select to authenticated
using (user_id = auth.uid());

create policy job_attempts_select_own on public.job_attempts
for select to authenticated
using (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
);

create policy job_events_select_own on public.job_events
for select to authenticated
using (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
);

create policy job_results_select_own on public.job_results
for select to authenticated
using (user_id = auth.uid());

create policy job_results_insert_own on public.job_results
for insert to authenticated
with check (user_id = auth.uid());

create policy artifacts_select_own on public.artifacts
for select to authenticated
using (user_id = auth.uid());

create policy artifacts_insert_own on public.artifacts
for insert to authenticated
with check (user_id = auth.uid());

create policy artifact_variants_select_own on public.artifact_variants
for select to authenticated
using (
  exists (
    select 1
    from public.artifacts a
    where a.id = artifact_id
      and a.user_id = auth.uid()
  )
);

create policy artifact_access_logs_select_own on public.artifact_access_logs
for select to authenticated
using (user_id = auth.uid());

create policy artifact_access_logs_insert_own on public.artifact_access_logs
for insert to authenticated
with check (user_id = auth.uid());

create policy audit_logs_select_own on public.audit_logs
for select to authenticated
using (user_id = auth.uid());

create policy storage_objects_select_owned on storage.objects
for select to authenticated
using (
  bucket_id in ('sensact-images', 'sensact-audio', 'sensact-video')
  and (storage.foldername(name))[1] = auth.uid()::text
);

create policy storage_objects_insert_owned on storage.objects
for insert to authenticated
with check (
  bucket_id in ('sensact-images', 'sensact-audio', 'sensact-video')
  and (storage.foldername(name))[1] = auth.uid()::text
);

create policy storage_objects_update_owned on storage.objects
for update to authenticated
using (
  bucket_id in ('sensact-images', 'sensact-audio', 'sensact-video')
  and (storage.foldername(name))[1] = auth.uid()::text
)
with check (
  bucket_id in ('sensact-images', 'sensact-audio', 'sensact-video')
  and (storage.foldername(name))[1] = auth.uid()::text
);

create policy storage_objects_delete_owned on storage.objects
for delete to authenticated
using (
  bucket_id in ('sensact-images', 'sensact-audio', 'sensact-video')
  and (storage.foldername(name))[1] = auth.uid()::text
);
