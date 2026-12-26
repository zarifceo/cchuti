-- Shared trips: a limit on nesting, no old versions for newcomers, and accounts that leave nothing behind when deleted.

-- Phones read these documents recursively. A real trip is about six levels deep. The sharing functions already turn a
-- broken check into the answer "trip_invalid".
alter table public.chhuti_trips add constraint chhuti_trips_not_too_deep check (not jsonb_path_exists(doc, '$.**{16}'));

-- What was taken out of a trip before somebody joined is none of their business. The owner still sees every version.
drop policy members_read on public.chhuti_history;
create policy members_read on public.chhuti_history for select to authenticated
    using (exists (select 1 from public.chhuti_members m
        where m.trip_id = chhuti_history.trip_id and m.user_id = (select auth.uid()) and (m.role = 'owner' or m.joined_at <= chhuti_history.saved_at)));

-- One trip without a person's comments, votes and "that's me". Everything else in it belongs to the group.
create function chhuti_private.without_person(doc jsonb, person text) returns jsonb
language plpgsql immutable set search_path = ''
as $$
declare
    list text;
    items jsonb;
begin
    foreach list in array array['comments','polls','stops','travellers'] loop
        if jsonb_typeof(doc -> list) is distinct from 'array' then continue; end if;
        select coalesce(jsonb_agg(case
            when jsonb_typeof(item) <> 'object' then item
            when list in ('polls','stops') and jsonb_typeof(item -> 'votes') = 'object' then jsonb_set(item, '{votes}', (item -> 'votes') - person)
            when list = 'travellers' and item ->> 'member' = person then item - 'member'
            else item end order by place), '[]')
        into items from jsonb_array_elements(doc -> list) with ordinality as entry(item, place)
        where list <> 'comments' or jsonb_typeof(item) <> 'object' or item ->> 'by' is distinct from person;
        doc := jsonb_set(doc, array[list], items);
    end loop;
    return doc;
end;
$$;
revoke all on function chhuti_private.without_person(jsonb, text) from public, anon, authenticated;

create or replace function public.chhuti_delete_account() returns boolean
language plpgsql security definer set search_path = ''
as $$
declare
    me uuid := (select auth.uid());
    theirs uuid;
begin
    if me is null then return false; end if;
    -- The trips this person owns go with the account. In the others only their own words and votes do.
    for theirs in
        select t.id from public.chhuti_trips t where t.owner_id <> me and t.id in (
            select trip_id from public.chhuti_members where user_id = me
            union select trip_id from public.chhuti_history where author_id = me)
        order by t.id for update
    loop
        -- A new revision, so that the other phones notice.
        update public.chhuti_trips set doc = chhuti_private.without_person(doc, me::text), revision = revision + 1, updated_by = null, updated_at = now()
            where id = theirs and doc is distinct from chhuti_private.without_person(doc, me::text);
        update public.chhuti_history set doc = chhuti_private.without_person(doc, me::text) where trip_id = theirs;
    end loop;
    delete from auth.users where id = me;
    return found;
end;
$$;
revoke all on function public.chhuti_delete_account() from public, anon;
grant execute on function public.chhuti_delete_account() to authenticated;
