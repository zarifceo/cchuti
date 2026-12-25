-- Each upload is a new immutable snapshot. There is no last-writer-wins overwrite.
create table public.chhuti_backups (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    payload jsonb not null check (
        jsonb_typeof(payload) = 'object'
        and payload ?& array['name','id','travellers','startDate','endDate']
        and octet_length(payload::text) <= 1048576
    )
);
create index chhuti_owner_time on public.chhuti_backups(owner_id,created_at desc);
alter table public.chhuti_backups enable row level security;
revoke all on public.chhuti_backups from public, anon, authenticated;
grant select, delete on public.chhuti_backups to authenticated;
grant insert(payload) on public.chhuti_backups to authenticated;
create policy own_read on public.chhuti_backups for select to authenticated
    using ((select auth.uid()) = owner_id);
create policy own_create on public.chhuti_backups for insert to authenticated
    with check ((select auth.uid()) = owner_id);
create policy own_delete on public.chhuti_backups for delete to authenticated
    using ((select auth.uid()) = owner_id);
