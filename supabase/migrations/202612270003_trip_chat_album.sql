-- A shared trip's own chat and photo album. Only the people on the trip reach them, whatever their role, and blocks from
-- the community don't apply here: these people already chose to travel together.

-- The number of the latest change in each chat. Taking a number locks the row, so numbers appear in order and a phone that
-- asks "what is new since 12" can never miss a slower 11. It never goes back when messages disappear.
create table chhuti_private.chat_heads (
    trip_id uuid primary key references public.chhuti_trips(id) on delete cascade,
    seq bigint not null
);

-- A message its author deleted stays as an empty row, so that the other phones hear about it.
create table public.chhuti_messages (
    id uuid primary key,
    trip_id uuid not null references public.chhuti_trips(id) on delete cascade,
    author uuid not null references auth.users(id) on delete cascade,
    name text not null,
    body text not null check (char_length(body) <= 2000),
    reply_to uuid references public.chhuti_messages(id) on delete set null,
    -- Its place in the chat, and the number of the last change to it.
    seq bigint not null,
    changed bigint not null,
    deleted boolean not null default false,
    created_at timestamptz not null default now(),
    unique (trip_id, seq),
    unique (trip_id, changed)
);
create index chhuti_messages_author on public.chhuti_messages(author);
create index chhuti_messages_reply on public.chhuti_messages(reply_to);

create table public.chhuti_album (
    id uuid primary key,
    trip_id uuid not null references public.chhuti_trips(id) on delete cascade,
    author uuid not null references auth.users(id) on delete cascade,
    name text not null,
    caption text not null default '' check (char_length(caption) <= 200),
    day date,
    width integer check (width between 1 and 10000),
    height integer check (height between 1 and 10000),
    created_at timestamptz not null default now()
);
create index chhuti_album_trip on public.chhuti_album(trip_id, created_at desc);
create index chhuti_album_author on public.chhuti_album(author);

alter table chhuti_private.chat_heads enable row level security;
alter table public.chhuti_messages enable row level security;
alter table public.chhuti_album enable row level security;
revoke all on chhuti_private.chat_heads, public.chhuti_messages, public.chhuti_album from public, anon, authenticated;

create function chhuti_private.need_trip(trip uuid) returns uuid
language plpgsql stable security definer set search_path = ''
as $$
declare me uuid := chhuti_private.caller();
begin
    perform chhuti_private.require_role(trip, array['owner','editor','viewer']);
    return me;
end;
$$;

create function chhuti_private.next_message(trip uuid) returns bigint
language sql security definer set search_path = ''
as $$
    insert into chhuti_private.chat_heads as h (trip_id, seq) values (trip, 1) on conflict (trip_id) do update set seq = h.seq + 1 returning seq
$$;

create function chhuti_private.message_card(m public.chhuti_messages, me uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', m.id, 'seq', m.seq, 'author', m.author, 'mine', m.author = me, 'body', m.body, 'replyTo', m.reply_to, 'deleted', m.deleted, 'at', m.created_at,
        'name', coalesce((select x.name from public.chhuti_members x where x.trip_id = m.trip_id and x.user_id = m.author), m.name))
$$;

-- The phone chooses the id, so a message sent again after a lost answer appears once.
create function public.chhuti_send(trip uuid, id uuid, body text, reply_to uuid default null) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.need_trip(trip);
    words text := chhuti_private.clean(body, true);
    number bigint;
    m public.chhuti_messages;
begin
    perform chhuti_private.one_at_a_time(id);
    select * into m from public.chhuti_messages x where x.id = chhuti_send.id;
    if found then
        if m.author <> me or m.trip_id <> trip then raise exception using errcode = 'PT409', message = 'message_taken'; end if;
        return chhuti_private.message_card(m, me);
    end if;
    if id is null or words = '' then raise exception using errcode = 'PT422', message = 'text_needed'; end if;
    if char_length(words) > 2000 then raise exception using errcode = 'PT422', message = 'text_too_long'; end if;
    -- An answer to something that has gone meanwhile is still worth sending.
    if not exists (select from public.chhuti_messages x where x.id = reply_to and x.trip_id = trip) then reply_to := null; end if;
    perform chhuti_private.spend('message', 500);
    number := chhuti_private.next_message(trip);
    insert into public.chhuti_messages(id, trip_id, author, name, body, reply_to, seq, changed)
        values (id, trip, me, (select x.name from public.chhuti_members x where x.trip_id = trip and x.user_id = me), words, reply_to, number, number) returning * into m;
    return chhuti_private.message_card(m, me);
exception
    when unique_violation then raise exception using errcode = 'PT409', message = 'message_taken';
end;
$$;

-- With [after]: everything written or deleted since. Otherwise the latest messages, or those before [before].
-- "last" is the number to ask after next time.
create function public.chhuti_messages_since(trip uuid, after bigint default null, before bigint default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.need_trip(trip);
    size constant integer := 60;
    page public.chhuti_messages[];
    head bigint := coalesce((select h.seq from chhuti_private.chat_heads h where h.trip_id = trip), 0);
    more boolean;
begin
    if after is not null then
        page := array(select m from public.chhuti_messages m where m.trip_id = trip and m.changed > after order by m.changed limit size + 1);
        more := cardinality(page) > size;
        page := page[1:size];
        if more then head := page[size].changed; end if;
    else
        page := array(select m from public.chhuti_messages m where m.trip_id = trip and (before is null or m.seq < before) order by m.seq desc limit size + 1);
        more := cardinality(page) > size;
        page := page[1:size];
    end if;
    return jsonb_build_object('messages', coalesce((select jsonb_agg(chhuti_private.message_card(page[i], me) order by page[i].seq) from generate_subscripts(page, 1) i), '[]'), 'more', more, 'last', head);
end;
$$;

create function public.chhuti_unsend(id uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.caller();
    trip uuid;
begin
    select m.trip_id into trip from public.chhuti_messages m where m.id = chhuti_unsend.id and m.author = me and not m.deleted;
    if not found then raise exception using errcode = 'PT404', message = 'message_not_found'; end if;
    perform chhuti_private.need_trip(trip);
    update public.chhuti_messages m set body = '', deleted = true, changed = chhuti_private.next_message(trip) where m.id = chhuti_unsend.id and not m.deleted;
    return true;
end;
$$;

-- The album: <trip>/<photo id>.jpg in the private bucket "album". The file goes up first, then chhuti_album_add lists it.

insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
    values ('album', 'album', false, 512000, array['image/jpeg'])
    on conflict (id) do update set public = excluded.public, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

create function chhuti_private.album_fits(path text, who uuid) returns boolean
language sql stable security definer set search_path = ''
as $$
    select path ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\.jpg$'
        and exists (select from public.chhuti_members where user_id = who and trip_id::text = split_part(path, '/', 1))
        and (select count(*) from storage.objects where bucket_id = 'album' and name like split_part(path, '/', 1) || '/%') < 120
        and not exists (select from chhuti_private.daily where user_id = who and kind = 'album' and used_on = (now() at time zone 'UTC')::date and used >= 200)
$$;
create function chhuti_private.may_add_to_album(path text) returns boolean
language sql stable security definer set search_path = ''
as $$ select chhuti_private.album_fits(path, (select auth.uid())) $$;
create function chhuti_private.my_trip_names() returns setof text
language sql stable security definer set search_path = ''
as $$ select t::text from chhuti_private.my_trips() t $$;
create function chhuti_private.owned_trip_names() returns setof text
language sql stable security definer set search_path = ''
as $$ select t::text from chhuti_private.owned_trips() t $$;
-- When the trip of this name was shared. Anybody may share a trip under the id of one that has ended, and files the first
-- one left behind must stay closed to them.
create function chhuti_private.shared_since(trip text) returns timestamptz
language sql stable security definer set search_path = ''
as $$ select created_at from public.chhuti_trips where id = trip::uuid $$;

create policy chhuti_album_add on storage.objects for insert to authenticated
    with check (bucket_id = 'album' and chhuti_private.may_add_to_album(name));
-- People who left a trip still reach what they added themselves, because their account has to be able to remove it.
create policy chhuti_album_see on storage.objects for select to authenticated
    using (bucket_id = 'album' and (owner_id = (select auth.uid())::text or case when split_part(name, '/', 1) in (select chhuti_private.my_trip_names())
        then created_at >= chhuti_private.shared_since(split_part(name, '/', 1)) else false end));
create policy chhuti_album_remove on storage.objects for delete to authenticated
    using (bucket_id = 'album' and (owner_id = (select auth.uid())::text or case when split_part(name, '/', 1) in (select chhuti_private.owned_trip_names())
        then created_at >= chhuti_private.shared_since(split_part(name, '/', 1)) else false end));

-- As for community photos: the rules hold again when the file has arrived.
create function chhuti_private.guard_album() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare who uuid;
begin
    if new.owner_id ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then who := new.owner_id::uuid; end if;
    perform pg_advisory_xact_lock(hashtextextended('chhuti_photo:' || split_part(new.name, '/', 1), 0));
    if who is null or not chhuti_private.album_fits(new.name, who) or not chhuti_private.count_today(who, 'album', 200) then
        raise exception using errcode = '42501', message = 'new row violates row-level security policy for table "objects"';
    end if;
    return new;
end;
$$;
create trigger chhuti_guard_album before insert on storage.objects for each row when (new.bucket_id = 'album') execute function chhuti_private.guard_album();

create function chhuti_private.photo_card(p public.chhuti_album, me uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', p.id, 'path', p.trip_id || '/' || p.id || '.jpg', 'author', p.author, 'mine', p.author = me, 'caption', p.caption, 'day', p.day,
        'width', p.width, 'height', p.height, 'at', p.created_at, 'name', coalesce((select x.name from public.chhuti_members x where x.trip_id = p.trip_id and x.user_id = p.author), p.name))
$$;

create function public.chhuti_album_add(trip uuid, id uuid, caption text default '', day date default null, width integer default null, height integer default null) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.need_trip(trip);
    words text := chhuti_private.clean(caption);
    p public.chhuti_album;
begin
    if char_length(words) > 200 then raise exception using errcode = 'PT422', message = 'text_too_long'; end if;
    -- Also keeps "infinity" out, which no phone could read.
    if day not between '2000-01-01' and '2100-12-31' then raise exception using errcode = 'PT422', message = 'photo_invalid'; end if;
    -- One at a time per trip, so that two phones can't both take the hundredth place.
    perform pg_advisory_xact_lock(hashtextextended('chhuti_album:' || trip::text, 0));
    select * into p from public.chhuti_album x where x.id = chhuti_album_add.id;
    if found then
        if p.author <> me or p.trip_id <> trip then raise exception using errcode = 'PT409', message = 'photo_taken'; end if;
        return chhuti_private.photo_card(p, me);
    end if;
    if not exists (select from storage.objects o where o.bucket_id = 'album' and o.name = trip || '/' || id || '.jpg' and o.owner_id = me::text) then
        raise exception using errcode = 'PT422', message = 'photo_missing';
    end if;
    if (select count(*) from public.chhuti_album x where x.trip_id = trip) >= 100 then raise exception using errcode = 'PT409', message = 'album_full'; end if;
    insert into public.chhuti_album(id, trip_id, author, name, caption, day, width, height)
        values (id, trip, me, (select x.name from public.chhuti_members x where x.trip_id = trip and x.user_id = me), words, day, width, height) returning * into p;
    return chhuti_private.photo_card(p, me);
exception
    when check_violation then raise exception using errcode = 'PT422', message = 'photo_invalid';
    when unique_violation then raise exception using errcode = 'PT409', message = 'photo_taken';
end;
$$;

create function public.chhuti_album_list(trip uuid) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
#variable_conflict use_variable
declare me uuid := chhuti_private.need_trip(trip);
begin
    return (select coalesce(jsonb_agg(chhuti_private.photo_card(p, me) order by p.created_at desc, p.id), '[]') from public.chhuti_album p where p.trip_id = trip);
end;
$$;

-- For whoever added it and for the trip's owner. Answers with the file, which the phone then removes through the Storage API.
create function public.chhuti_album_remove(id uuid) returns text
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.caller();
    trip uuid; whose uuid;
begin
    select p.trip_id, p.author into trip, whose from public.chhuti_album p where p.id = chhuti_album_remove.id;
    if not found or chhuti_private.my_role(trip) is null then raise exception using errcode = 'PT404', message = 'photo_not_found'; end if;
    if whose <> me and chhuti_private.my_role(trip) <> 'owner' then raise exception using errcode = 'PT403', message = 'not_allowed'; end if;
    delete from public.chhuti_album p where p.id = chhuti_album_remove.id;
    return trip || '/' || id || '.jpg';
end;
$$;

-- Files. Deleting rows of storage.objects with SQL is refused by Supabase, and forcing it would only lose track of a file
-- that stays on the disk. So files are always removed through the Storage API: by the phone before it deletes a trip or an
-- account, and by the function "tidy" for whatever a phone left behind.

-- What has to go with this account or, with [trip], with that shared trip. At most 1000 at a time.
create function public.chhuti_my_files(trip uuid default null) returns table(bucket text, path text)
language plpgsql stable security definer set search_path = ''
as $$
#variable_conflict use_variable
declare me uuid := chhuti_private.caller();
begin
    if trip is not null then perform chhuti_private.require_role(trip, array['owner']); end if;
    return query select o.bucket_id, o.name from storage.objects o where
        (trip is null and o.bucket_id = 'community' and o.name like me::text || '/%')
        or (trip is null and o.bucket_id = 'album' and o.owner_id = me::text)
        or (o.bucket_id = 'album' and split_part(o.name, '/', 1) in (select t.id::text from public.chhuti_trips t where t.id in (select chhuti_private.owned_trips()) and t.created_at <= o.created_at) and (trip is null or split_part(o.name, '/', 1) = trip::text))
        order by o.bucket_id, o.name limit 1000;
end;
$$;

-- Files nothing points to. Those of deleted accounts and trips at once, others after a day, because a phone uploads first
-- and posts afterwards.
create table chhuti_private.tidied (only_row boolean primary key default true check (only_row), at timestamptz not null default 'epoch');
insert into chhuti_private.tidied default values;
alter table chhuti_private.tidied enable row level security;
revoke all on chhuti_private.tidied from public, anon, authenticated;

create function public.chhuti_orphans(most integer default 200, pause integer default 0) returns table(bucket text, path text)
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
begin
    -- Anybody may ask for a tidy, so it runs at most once in [pause] seconds.
    update chhuti_private.tidied t set at = clock_timestamp() where t.at <= clock_timestamp() - make_interval(secs => pause);
    if not found then return; end if;
    delete from public.chhuti_travelling t where t.until < current_date;
    delete from chhuti_private.used_ids u where u.at < now() - interval '1 day';
    return query select o.bucket_id, o.name from storage.objects o where
        (o.bucket_id = 'community'
            and not exists (select from public.chhuti_posts p where p.photos @> array[o.name])
            and not exists (select from public.chhuti_profiles p where p.avatar = o.name)
            and (o.created_at < now() - interval '1 day' or not exists (select from auth.users u where u.id::text = split_part(o.name, '/', 1))))
        or (o.bucket_id = 'album'
            and not exists (select from public.chhuti_album a where a.trip_id || '/' || a.id || '.jpg' = o.name)
            and (o.created_at < now() - interval '1 day' or not exists (select from public.chhuti_trips t where t.id::text = split_part(o.name, '/', 1) and t.created_at <= o.created_at)
                or not exists (select from auth.users u where u.id::text = o.owner_id)))
        order by o.created_at limit least(greatest(most, 1), 1000);
end;
$$;

revoke all on all functions in schema chhuti_private from public;
grant execute on function chhuti_private.may_add_to_album(text), chhuti_private.my_trip_names(), chhuti_private.owned_trip_names(), chhuti_private.shared_since(text) to authenticated;
do $$
declare f regprocedure;
begin
    foreach f in array array[
        'public.chhuti_send(uuid,uuid,text,uuid)', 'public.chhuti_messages_since(uuid,bigint,bigint)', 'public.chhuti_unsend(uuid)',
        'public.chhuti_album_add(uuid,uuid,text,date,integer,integer)', 'public.chhuti_album_list(uuid)', 'public.chhuti_album_remove(uuid)', 'public.chhuti_my_files(uuid)']::regprocedure[]
    loop
        execute format('revoke all on function %s from public, anon', f);
        execute format('grant execute on function %s to authenticated', f);
    end loop;
    execute 'revoke all on function public.chhuti_orphans(integer,integer) from public, anon, authenticated';
    execute 'grant execute on function public.chhuti_orphans(integer,integer) to service_role';
end $$;
