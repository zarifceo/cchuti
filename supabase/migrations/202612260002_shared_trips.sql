-- Shared trips. Members read through row-level security. Every write goes through a function that checks the caller's role.
-- Error codes beginning PT become the HTTP status of the reply. The message is a stable name the app translates.
create schema if not exists chhuti_private;
revoke all on schema chhuti_private from public;
grant usage on schema chhuti_private to authenticated;

create table public.chhuti_trips (
    id uuid primary key,
    owner_id uuid not null references auth.users(id) on delete cascade,
    revision integer not null default 1 check (revision > 0),
    doc jsonb not null check (
        jsonb_typeof(doc) = 'object'
        and doc ?& array['name','id','travellers','startDate','endDate']
        and octet_length(doc::text) <= 524288
    ),
    updated_by uuid references auth.users(id) on delete set null,
    updated_at timestamptz not null default now(),
    created_at timestamptz not null default now()
);
create index chhuti_trips_owner on public.chhuti_trips(owner_id);
create index chhuti_trips_editor on public.chhuti_trips(updated_by);

create table public.chhuti_members (
    trip_id uuid not null references public.chhuti_trips(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    role text not null check (role in ('owner','editor','viewer')),
    name text not null check (char_length(btrim(name)) between 1 and 60),
    joined_at timestamptz not null default now(),
    primary key (trip_id, user_id)
);
create index chhuti_members_user on public.chhuti_members(user_id);
create unique index chhuti_one_owner on public.chhuti_members(trip_id) where role = 'owner';

-- Only a hash is stored. The code itself is shown once, to the person who made it.
create table public.chhuti_invites (
    id uuid primary key default gen_random_uuid(),
    trip_id uuid not null references public.chhuti_trips(id) on delete cascade,
    code_hash bytea not null unique,
    role text not null check (role in ('editor','viewer')),
    uses_left integer not null check (uses_left >= 0),
    expires_at timestamptz not null,
    created_at timestamptz not null default now()
);
create index chhuti_invites_trip on public.chhuti_invites(trip_id);

-- One row per person per editing session, so the trip can be put back as it was.
create table public.chhuti_history (
    trip_id uuid not null references public.chhuti_trips(id) on delete cascade,
    revision integer not null,
    author_id uuid references auth.users(id) on delete set null,
    started_at timestamptz not null default now(),
    saved_at timestamptz not null default now(),
    changes jsonb not null default '[]',
    doc jsonb not null,
    primary key (trip_id, revision)
);
create index chhuti_history_author on public.chhuti_history(author_id);

create table chhuti_private.join_attempts (
    user_id uuid primary key references auth.users(id) on delete cascade,
    window_start timestamptz not null,
    attempts integer not null
);

create function chhuti_private.my_trips() returns setof uuid
language sql stable security definer set search_path = ''
as $$ select trip_id from public.chhuti_members where user_id = (select auth.uid()) $$;

create function chhuti_private.my_role(trip uuid) returns text
language sql stable security definer set search_path = ''
as $$ select role from public.chhuti_members where trip_id = trip and user_id = (select auth.uid()) $$;

create function chhuti_private.owned_trips() returns setof uuid
language sql stable security definer set search_path = ''
as $$ select trip_id from public.chhuti_members where user_id = (select auth.uid()) and role = 'owner' $$;

revoke all on all functions in schema chhuti_private from public;
revoke all on all tables in schema chhuti_private from public;
grant execute on function chhuti_private.my_trips(), chhuti_private.owned_trips() to authenticated;

alter table public.chhuti_trips enable row level security;
alter table public.chhuti_members enable row level security;
alter table public.chhuti_invites enable row level security;
alter table public.chhuti_history enable row level security;
alter table chhuti_private.join_attempts enable row level security;
revoke all on public.chhuti_trips, public.chhuti_members, public.chhuti_invites, public.chhuti_history from public, anon, authenticated;
grant select on public.chhuti_trips, public.chhuti_members, public.chhuti_history to authenticated;
grant select (id, trip_id, role, uses_left, expires_at, created_at) on public.chhuti_invites to authenticated;

create policy members_read on public.chhuti_trips for select to authenticated
    using (id in (select chhuti_private.my_trips()));
create policy members_read on public.chhuti_members for select to authenticated
    using (trip_id in (select chhuti_private.my_trips()));
create policy members_read on public.chhuti_history for select to authenticated
    using (trip_id in (select chhuti_private.my_trips()));
create policy owner_reads on public.chhuti_invites for select to authenticated
    using (trip_id in (select chhuti_private.owned_trips()));

-- Turns "who am I on this trip" into a clear refusal. Someone outside the trip learns nothing about whether it exists.
create function chhuti_private.require_role(trip uuid, allowed text[]) returns void
language plpgsql stable security definer set search_path = ''
as $$
declare mine text := chhuti_private.my_role(trip);
begin
    if mine is null then raise exception using errcode = 'PT404', message = 'trip_not_found'; end if;
    if not mine = any(allowed) then raise exception using errcode = 'PT403', message = 'not_allowed'; end if;
end;
$$;

-- Appends to the author's current session, or starts a new row after ten minutes or when someone else edited in between.
create function chhuti_private.remember(trip uuid, new_revision integer, new_doc jsonb, new_changes jsonb) returns void
language plpgsql security definer set search_path = ''
as $$
declare
    last_row public.chhuti_history%rowtype;
    me uuid := (select auth.uid());
begin
    select * into last_row from public.chhuti_history where trip_id = trip order by revision desc limit 1;
    if last_row.author_id = me and last_row.started_at > now() - interval '10 minutes' and last_row.revision > 1 then
        update public.chhuti_history set revision = new_revision, saved_at = now(), doc = new_doc,
            changes = case when jsonb_array_length(last_row.changes) < 60 then last_row.changes || new_changes else last_row.changes end
            where trip_id = trip and revision = last_row.revision;
    else
        insert into public.chhuti_history(trip_id, revision, author_id, changes, doc)
            values (trip, new_revision, me, new_changes, new_doc);
        delete from public.chhuti_history where trip_id = trip and revision not in (
            select revision from public.chhuti_history where trip_id = trip order by revision desc limit 40);
    end if;
end;
$$;

-- Safe to repeat. A phone that never heard the first answer gets the same trip back instead of a second one.
create function public.chhuti_share_trip(trip uuid, doc jsonb, name text) returns integer
language plpgsql security definer set search_path = ''
as $$
declare
    me uuid := (select auth.uid());
    current_revision integer;
begin
    if me is null then raise exception using errcode = 'PT401', message = 'signed_out'; end if;
    perform pg_advisory_xact_lock(hashtextextended('chhuti_share:' || me::text, 0));
    select revision into current_revision from public.chhuti_trips where id = trip;
    if found then
        if chhuti_private.my_role(trip) is null then raise exception using errcode = 'PT409', message = 'trip_taken'; end if;
        return current_revision;
    end if;
    if (select count(*) from public.chhuti_trips where owner_id = me) >= 60 then
        raise exception using errcode = 'PT409', message = 'trip_limit';
    end if;
    insert into public.chhuti_trips(id, owner_id, doc, updated_by) values (trip, me, doc, me);
    insert into public.chhuti_members(trip_id, user_id, role, name) values (trip, me, 'owner', btrim(name));
    insert into public.chhuti_history(trip_id, revision, author_id, doc) values (trip, 1, me, doc);
    return 1;
exception
    when unique_violation then raise exception using errcode = 'PT409', message = 'trip_taken';
    when check_violation then raise exception using errcode = 'PT422', message = 'trip_invalid';
end;
$$;

-- Accepts an edit only on top of the revision the phone last saw. Otherwise the phone fetches, merges and tries again.
create function public.chhuti_push_trip(trip uuid, expected integer, doc jsonb, changes jsonb default '[]') returns integer
language plpgsql security definer set search_path = ''
as $$
declare current_revision integer;
begin
    perform chhuti_private.require_role(trip, array['owner','editor']);
    if jsonb_typeof(changes) is distinct from 'array' or jsonb_array_length(changes) > 40 or octet_length(changes::text) > 8192 then
        raise exception using errcode = 'PT422', message = 'trip_invalid';
    end if;
    select revision into current_revision from public.chhuti_trips where id = trip for update;
    -- The role is read again after the lock, in case the owner removed this person while the request waited.
    perform chhuti_private.require_role(trip, array['owner','editor']);
    if current_revision is distinct from expected then
        raise exception using errcode = 'PT409', message = 'stale', detail = current_revision::text;
    end if;
    update public.chhuti_trips set doc = chhuti_push_trip.doc, revision = expected + 1, updated_by = (select auth.uid()), updated_at = now()
        where id = trip;
    perform chhuti_private.remember(trip, expected + 1, doc, changes);
    return expected + 1;
exception
    when check_violation then raise exception using errcode = 'PT422', message = 'trip_invalid';
end;
$$;

create function public.chhuti_create_invite(trip uuid, role text, days integer default 7) returns text
language plpgsql security definer set search_path = ''
as $$
declare
    -- No I, L, O or U, so a code read out over the phone survives.
    letters constant text := '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
    noise bytea := sha256(uuid_send(gen_random_uuid()) || uuid_send(gen_random_uuid()));
    code text := '';
begin
    perform chhuti_private.require_role(trip, array['owner']);
    if role not in ('editor','viewer') or days not between 1 and 30 then
        raise exception using errcode = 'PT422', message = 'invite_invalid';
    end if;
    perform 1 from public.chhuti_trips where id = trip for update;
    delete from public.chhuti_invites where trip_id = trip and (expires_at < now() or uses_left = 0);
    if (select count(*) from public.chhuti_invites where trip_id = trip) >= 10 then
        raise exception using errcode = 'PT409', message = 'invite_limit';
    end if;
    for i in 0..9 loop code := code || substr(letters, (get_byte(noise, i) & 31) + 1, 1); end loop;
    insert into public.chhuti_invites(trip_id, code_hash, role, uses_left, expires_at)
        values (trip, sha256(convert_to(code, 'UTF8')), role, 20, now() + make_interval(days => days));
    return code;
end;
$$;

create function public.chhuti_revoke_invite(invite uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
begin
    delete from public.chhuti_invites where id = invite and trip_id in (select chhuti_private.owned_trips());
    return found;
end;
$$;

create function public.chhuti_join_trip(code text, name text) returns table(trip_id uuid, role text)
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_column
declare
    me uuid := (select auth.uid());
    clean text := translate(upper(regexp_replace(coalesce(code, ''), '[^A-Za-z0-9]', '', 'g')), 'OIL', '011');
    invite public.chhuti_invites%rowtype;
    tries integer;
begin
    if me is null then raise exception using errcode = 'PT401', message = 'signed_out'; end if;
    insert into chhuti_private.join_attempts as a (user_id, window_start, attempts) values (me, now(), 1)
        on conflict (user_id) do update set
            window_start = case when a.window_start < now() - interval '1 hour' then now() else a.window_start end,
            attempts = case when a.window_start < now() - interval '1 hour' then 1 else a.attempts + 1 end
        returning a.attempts into tries;
    -- Failures must be counted, so they are returned as rows instead of raised as errors that would roll the count back.
    if tries > 20 then return query select null::uuid, 'too_many_attempts'; return; end if;
    select * into invite from public.chhuti_invites i where i.code_hash = sha256(convert_to(clean, 'UTF8')) for update;
    if not found or invite.expires_at < now() then return query select null::uuid, 'invite_not_found'; return; end if;
    if exists (select from public.chhuti_members m where m.trip_id = invite.trip_id and m.user_id = me) then
        return query select m.trip_id, m.role from public.chhuti_members m where m.trip_id = invite.trip_id and m.user_id = me;
        return;
    end if;
    if invite.uses_left < 1 then return query select null::uuid, 'invite_not_found'; return; end if;
    if char_length(btrim(coalesce(name, ''))) not between 1 and 60 then return query select null::uuid, 'name_needed'; return; end if;
    if (select count(*) from public.chhuti_members m where m.trip_id = invite.trip_id) >= 40 then
        return query select null::uuid, 'trip_full'; return;
    end if;
    insert into public.chhuti_members(trip_id, user_id, role, name) values (invite.trip_id, me, invite.role, btrim(name));
    update public.chhuti_invites i set uses_left = i.uses_left - 1 where i.id = invite.id;
    delete from chhuti_private.join_attempts a where a.user_id = me;
    return query select invite.trip_id, invite.role;
end;
$$;

-- Naming someone owner hands the trip over. The previous owner stays as an editor.
create function public.chhuti_set_role(trip uuid, member uuid, role text) returns void
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare me uuid := (select auth.uid());
begin
    perform 1 from public.chhuti_trips t where t.id = trip for update;
    perform chhuti_private.require_role(trip, array['owner']);
    if role not in ('owner','editor','viewer') or member = me then
        raise exception using errcode = 'PT422', message = 'role_invalid';
    end if;
    if not exists (select from public.chhuti_members m where m.trip_id = trip and m.user_id = member) then
        raise exception using errcode = 'PT404', message = 'member_not_found';
    end if;
    if role = 'owner' then
        update public.chhuti_members m set role = 'editor' where m.trip_id = trip and m.user_id = me;
        update public.chhuti_trips t set owner_id = member where t.id = trip;
    end if;
    update public.chhuti_members m set role = chhuti_set_role.role where m.trip_id = trip and m.user_id = member;
    -- Otherwise somebody could leave and come back as an editor with the code they first joined with.
    if role = 'viewer' then delete from public.chhuti_invites i where i.trip_id = trip; end if;
end;
$$;

-- The owner removes anyone else. Everyone else can only remove themselves.
create function public.chhuti_remove_member(trip uuid, member uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := (select auth.uid());
    mine text;
begin
    perform 1 from public.chhuti_trips t where t.id = trip for update;
    mine := chhuti_private.my_role(trip);
    if mine is null then raise exception using errcode = 'PT404', message = 'trip_not_found'; end if;
    if mine = 'owner' and member = me then raise exception using errcode = 'PT409', message = 'owner_must_hand_over'; end if;
    if mine <> 'owner' and member <> me then raise exception using errcode = 'PT403', message = 'not_allowed'; end if;
    -- The person being removed may still know a code, so the open ones end with their membership.
    if member <> me then delete from public.chhuti_invites i where i.trip_id = trip; end if;
    delete from public.chhuti_members m where m.trip_id = trip and m.user_id = member;
    return found;
end;
$$;

create function public.chhuti_rename_me(trip uuid, name text) returns void
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
begin
    if char_length(btrim(coalesce(name, ''))) not between 1 and 60 then
        raise exception using errcode = 'PT422', message = 'name_needed';
    end if;
    update public.chhuti_members m set name = btrim(chhuti_rename_me.name) where m.trip_id = trip and m.user_id = (select auth.uid());
    if not found then raise exception using errcode = 'PT404', message = 'trip_not_found'; end if;
end;
$$;

-- Removes the shared copy, its history and its invites. Phones keep what they already have.
create function public.chhuti_stop_sharing(trip uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
begin
    perform chhuti_private.require_role(trip, array['owner']);
    delete from public.chhuti_trips where id = trip;
    return found;
end;
$$;

revoke all on all functions in schema chhuti_private from public;
grant execute on function chhuti_private.my_trips(), chhuti_private.owned_trips() to authenticated;
do $$
declare f regprocedure;
begin
    foreach f in array array[
        'public.chhuti_share_trip(uuid,jsonb,text)', 'public.chhuti_push_trip(uuid,integer,jsonb,jsonb)',
        'public.chhuti_create_invite(uuid,text,integer)', 'public.chhuti_revoke_invite(uuid)', 'public.chhuti_join_trip(text,text)',
        'public.chhuti_set_role(uuid,uuid,text)', 'public.chhuti_remove_member(uuid,uuid)', 'public.chhuti_rename_me(uuid,text)',
        'public.chhuti_stop_sharing(uuid)']::regprocedure[]
    loop
        execute format('revoke all on function %s from public, anon', f);
        execute format('grant execute on function %s to authenticated', f);
    end loop;
end $$;
