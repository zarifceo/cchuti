-- Chhuti 3.2 for a fresh Supabase project. Run once in SQL Editor instead of applying the three separate migrations.
begin;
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
-- No target id is accepted. Backups cascade from the authenticated user.
create function public.chhuti_delete_account() returns boolean
language plpgsql security definer set search_path = ''
as $$
begin
    delete from auth.users where id = auth.uid();
    return found;
end;
$$;
revoke all on function public.chhuti_delete_account() from public, anon;
grant execute on function public.chhuti_delete_account() to authenticated;
-- One counter per account. Only this function may modify it.
create table public.chhuti_place_usage (
    owner_id uuid primary key references auth.users(id) on delete cascade,
    used_on date not null,
    lookups integer not null
);
alter table public.chhuti_place_usage enable row level security;
revoke all on public.chhuti_place_usage from public, anon, authenticated;
create function public.chhuti_place_quota() returns boolean
language plpgsql security definer set search_path = ''
as $$
declare
    today date := (now() at time zone 'UTC')::date;
begin
    if auth.uid() is null then return false; end if;
    insert into public.chhuti_place_usage as usage (owner_id, used_on, lookups)
        values (auth.uid(), today, 1)
        on conflict (owner_id) do update
        set used_on = today, lookups = case when usage.used_on = today then usage.lookups + 1 else 1 end
        where usage.used_on <> today or usage.lookups < 20;
    return found;
end;
$$;
revoke all on function public.chhuti_place_quota() from public, anon;
grant execute on function public.chhuti_place_quota() to authenticated;
notify pgrst, 'reload schema';
commit;
