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
