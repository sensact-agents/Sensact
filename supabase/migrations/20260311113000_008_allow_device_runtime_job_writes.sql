create policy device_jobs_update_own on public.device_jobs
for update to authenticated
using (user_id = auth.uid())
with check (user_id = auth.uid());

create policy job_attempts_insert_own on public.job_attempts
for insert to authenticated
with check (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
);

create policy job_attempts_update_own on public.job_attempts
for update to authenticated
using (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
)
with check (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
);

create policy job_events_insert_own on public.job_events
for insert to authenticated
with check (
  exists (
    select 1
    from public.device_jobs dj
    where dj.id = job_id
      and dj.user_id = auth.uid()
  )
);
