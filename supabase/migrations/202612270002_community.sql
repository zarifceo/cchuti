-- Community: profiles, published trips, moments and tips. Nobody reads or writes these tables directly. Every call goes
-- through a function that knows who is asking, so blocks and reviews apply everywhere at once.
-- Error codes beginning PT become the HTTP status of the reply. The message is a stable name the app translates.
create schema if not exists chhuti_private;

-- One row. review: "ai" keeps new posts and comments with their author until the review passes, "off" shows them at once.
create table chhuti_private.community_settings (
    only_row boolean primary key default true check (only_row),
    review text not null default 'ai' check (review in ('ai','off'))
);
insert into chhuti_private.community_settings default values;

create table chhuti_private.daily (
    user_id uuid not null references auth.users(id) on delete cascade,
    kind text not null,
    used_on date not null,
    used integer not null,
    primary key (user_id, kind)
);

-- Ids of deleted posts and comments, for a day. A review that is still running must not pass a new text under the same id.
create table chhuti_private.used_ids (id uuid primary key, at timestamptz not null default now());

create table public.chhuti_profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    handle text not null unique check (handle ~ '^[a-z0-9_]{3,20}$'),
    name text not null check (char_length(name) between 1 and 60),
    bio text not null default '' check (char_length(bio) <= 300),
    home text not null default '' check (char_length(home) <= 60),
    countries text[] not null default '{}' check (cardinality(countries) <= 200),
    avatar text,
    created_at timestamptz not null default now()
);

create table public.chhuti_posts (
    id uuid primary key,
    author uuid not null references public.chhuti_profiles(id) on delete cascade,
    kind text not null check (kind in ('trip','moment','tip')),
    title text not null default '' check (char_length(title) <= 120),
    body text not null default '' check (char_length(body) <= 4000),
    country text check (country ~ '^[a-z][a-z-]{1,39}$'),
    guide text check (guide ~ '^[a-z0-9-]{1,60}$'),
    days integer check (days between 1 and 366),
    doc jsonb check (octet_length(doc::text) <= 262144),
    photos text[] not null default '{}' check (cardinality(photos) <= 8),
    status text not null check (status in ('review','live','blocked','hidden')),
    reason text not null default '',
    likes integer not null default 0,
    saves integer not null default 0,
    comments integer not null default 0,
    score integer generated always as (likes + saves * 2 + comments) stored,
    created_at timestamptz not null default now(),
    check ((kind = 'trip') = (doc is not null))
);
create index chhuti_posts_author on public.chhuti_posts(author, created_at desc);
create index chhuti_posts_latest on public.chhuti_posts(created_at desc, id desc) where status = 'live';
create index chhuti_posts_popular on public.chhuti_posts(score desc, created_at desc, id desc) where status = 'live';
create index chhuti_posts_waiting on public.chhuti_posts(created_at) where status in ('review','hidden');
create index chhuti_posts_photos on public.chhuti_posts using gin (photos);

create table public.chhuti_follows (
    follower uuid not null references public.chhuti_profiles(id) on delete cascade,
    followed uuid not null references public.chhuti_profiles(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (follower, followed),
    check (follower <> followed)
);
create index chhuti_follows_followed on public.chhuti_follows(followed);

create table public.chhuti_likes (
    user_id uuid not null references auth.users(id) on delete cascade,
    post_id uuid not null references public.chhuti_posts(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, post_id)
);
create index chhuti_likes_post on public.chhuti_likes(post_id);

create table public.chhuti_saves (
    user_id uuid not null references auth.users(id) on delete cascade,
    post_id uuid not null references public.chhuti_posts(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, post_id)
);
create index chhuti_saves_post on public.chhuti_saves(post_id);
create index chhuti_saves_time on public.chhuti_saves(user_id, created_at desc, post_id desc);

create table public.chhuti_comments (
    id uuid primary key,
    post_id uuid not null references public.chhuti_posts(id) on delete cascade,
    author uuid not null references public.chhuti_profiles(id) on delete cascade,
    body text not null check (char_length(body) between 1 and 1000),
    status text not null check (status in ('review','live','blocked','hidden')),
    reason text not null default '',
    created_at timestamptz not null default now()
);
create index chhuti_comments_post on public.chhuti_comments(post_id, created_at, id);
create index chhuti_comments_author on public.chhuti_comments(author);
create index chhuti_comments_waiting on public.chhuti_comments(created_at) where status in ('review','hidden');

-- [target] is a post, a comment or a person. Reports about a person wait for the owner, because three accounts must not
-- be enough to silence somebody.
create table public.chhuti_reports (
    reporter uuid not null references auth.users(id) on delete cascade,
    kind text not null check (kind in ('post','comment','person')),
    target uuid not null,
    reason text not null check (reason in ('spam','rude','unsafe','private','false','other')),
    note text not null default '' check (char_length(note) <= 500),
    handled boolean not null default false,
    created_at timestamptz not null default now(),
    primary key (reporter, kind, target)
);
create index chhuti_reports_target on public.chhuti_reports(kind, target) where not handled;

create table public.chhuti_blocks (
    blocker uuid not null references auth.users(id) on delete cascade,
    blocked uuid not null references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (blocker, blocked),
    check (blocker <> blocked)
);
create index chhuti_blocks_blocked on public.chhuti_blocks(blocked);

-- Only a country and a last day. No city, no start.
create table public.chhuti_travelling (
    user_id uuid primary key references public.chhuti_profiles(id) on delete cascade,
    country text not null check (country ~ '^[a-z][a-z-]{1,39}$'),
    until date not null
);
create index chhuti_travelling_country on public.chhuti_travelling(country, until);

do $$
declare t text;
begin
    foreach t in array array['public.chhuti_profiles','public.chhuti_posts','public.chhuti_follows','public.chhuti_likes','public.chhuti_saves',
        'public.chhuti_comments','public.chhuti_reports','public.chhuti_blocks','public.chhuti_travelling','chhuti_private.community_settings','chhuti_private.daily','chhuti_private.used_ids'] loop
        execute format('alter table %s enable row level security', t);
        execute format('revoke all on %s from public, anon, authenticated', t);
    end loop;
end $$;

-- Helpers

create function chhuti_private.caller() returns uuid
language plpgsql stable security definer set search_path = ''
as $$
declare me uuid := (select auth.uid());
begin
    if me is null then raise exception using errcode = 'PT401', message = 'signed_out'; end if;
    return me;
end;
$$;

create function chhuti_private.member() returns uuid
language plpgsql stable security definer set search_path = ''
as $$
declare me uuid := chhuti_private.caller();
begin
    if not exists (select from public.chhuti_profiles where id = me) then raise exception using errcode = 'PT409', message = 'profile_needed'; end if;
    return me;
end;
$$;

-- One more of something today, or false. Deleting what was made doesn't give the allowance back.
create function chhuti_private.count_today(who uuid, what text, most integer) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare today date := (now() at time zone 'UTC')::date;
begin
    insert into chhuti_private.daily as d (user_id, kind, used_on, used) values (who, what, today, 1)
        on conflict (user_id, kind) do update set used_on = today, used = case when d.used_on = today then d.used + 1 else 1 end
        where d.used_on <> today or d.used < most;
    return found;
end;
$$;

create function chhuti_private.spend(what text, most integer) returns void
language plpgsql security definer set search_path = ''
as $$
begin
    if not chhuti_private.count_today(chhuti_private.caller(), what, most) then raise exception using errcode = 'PT429', message = 'daily_limit', detail = what; end if;
end;
$$;

-- The phone chooses ids and may send the same thing twice at once. The second one waits here and then finds the first.
create function chhuti_private.one_at_a_time(id uuid) returns void
language sql volatile security definer set search_path = ''
as $$ select pg_advisory_xact_lock(hashtextextended('chhuti_id:' || id::text, 0)) $$;

create function chhuti_private.apart(a uuid, b uuid) returns boolean
language sql stable security definer set search_path = ''
as $$ select exists (select from public.chhuti_blocks where (blocker = a and blocked = b) or (blocker = b and blocked = a)) $$;

-- Text as people type it, without characters that change direction or can't be seen, because those hide words from readers
-- that a review still reads. The two joiners stay, Bengali and emoji need them. One line unless [lines].
create function chhuti_private.clean(value text, lines boolean default false) returns text
language sql immutable set search_path = ''
as $$
    select case when tidy ~ U&'^[\\s\00A0\1680\2000-\200D\202F\205F\2800\3000\FE00-\FE0F]*$' then '' else tidy end from (
        select btrim(case when lines then regexp_replace(regexp_replace(t, '[^\S\n]+', ' ', 'g'), '( ?\n ?){3,}', E'\n\n', 'g') else regexp_replace(t, '\s+', ' ', 'g') end, E' \n')
        from (select regexp_replace(replace(coalesce(value, ''), E'\r', ''),
            U&'[\0001-\0008\000B\000C\000E-\001F\007F-\009F\00AD\061C\115F\1160\180E\200B\200E\200F\202A-\202E\2060-\206F\3164\FEFF\FFA0\FFF9-\FFFB\+0E0000-\+0E007F]', '', 'g')) as x(t)) as y(tidy)
$$;

-- Published trips

-- A headline somebody wrote for their own group can hold a date, a phone number, an address or a link. Those are dropped whole.
create function chhuti_private.clean_headline(value jsonb, most integer) returns text
language sql immutable set search_path = ''
as $$
    select case when plain ~ '\d{4}[-/.]\d{1,2}[-/.]\d{1,2}|\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}|\d[\d -]{6,}\d|@|://|www\.'
        or plain ~* ('(^|[^0-9])\d{1,2}(st|nd|rd|th)?[ ,-]*(of )?' || months) or plain ~* (months || '[ ,.-]*\d{1,2}([^0-9]|$)')
        then '' else t end
    from (select left(chhuti_private.clean(case when jsonb_typeof(value) = 'string' then value #>> '{}' end), most)) as x(t),
        lateral (select translate(t, '০১২৩৪৫৬৭৮৯', '0123456789')) as y(plain),
        (select '(\m(jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sept?(ember)?|oct(ober)?|nov(ember)?|dec(ember)?)\M|জানু|ফেব্রু|মার্চ|এপ্রিল|জুন|জুলাই|আগস্ট|সেপ্টে|অক্টো|নভে|ডিসে)') as z(months)
$$;

create function chhuti_private.clean_place(value jsonb) returns jsonb
language plpgsql immutable set search_path = ''
as $$
declare
    called text := left(chhuti_private.clean(case when jsonb_typeof(value -> 'name') = 'string' then value ->> 'name' end), 120);
    lat numeric; lon numeric;
begin
    if called = '' or jsonb_typeof(value -> 'lat') is distinct from 'number' or jsonb_typeof(value -> 'lon') is distinct from 'number' then return null; end if;
    lat := (value ->> 'lat')::numeric; lon := (value ->> 'lon')::numeric;
    if lat not between -90 and 90 or lon not between -180 and 180 then return null; end if;
    return jsonb_strip_nulls(jsonb_build_object('name', called,
        'area', left(chhuti_private.clean(case when jsonb_typeof(value -> 'area') = 'string' then value ->> 'area' end), 120),
        'lat', round(lat, 5), 'lon', round(lon, 5),
        'country', case when value ->> 'country' ~ '^[a-z][a-z-]{1,39}$' then value ->> 'country' end,
        'guide', case when value ->> 'guide' ~ '^[a-z0-9-]{1,60}(/[a-z0-9-]{1,60})?$' then value ->> 'guide' end));
end;
$$;

create function chhuti_private.whole(value jsonb, low integer, high integer) returns integer
language sql immutable set search_path = ''
as $$ select case when jsonb_typeof(value) = 'number' then case when (value #>> '{}')::numeric between low and high then round((value #>> '{}')::numeric)::integer end end $$;

-- Builds a new document from named fields only. Whatever else a phone sends, by mistake or on purpose, is never copied.
create function chhuti_private.clean_trip(doc jsonb) returns jsonb
language plpgsql immutable set search_path = ''
as $$
declare
    length integer := chhuti_private.whole(doc -> 'days', 1, 366);
    plan jsonb; stops jsonb;
begin
    if jsonb_typeof(doc) is distinct from 'object' or length is null or octet_length(doc::text) > 524288
        or jsonb_typeof(doc -> 'stops') is distinct from 'array' or jsonb_typeof(coalesce(doc -> 'plan', '[]')) <> 'array' then return null; end if;
    select coalesce(jsonb_agg(jsonb_strip_nulls(jsonb_build_object('day', n, 'title', title, 'city', city, 'transport', transport)) order by n), '[]') into plan from (
        select distinct on (n) n, title, city, transport from (
            select nr, chhuti_private.whole(item -> 'day', 1, length) as n, chhuti_private.clean_headline(item -> 'title', 80) as title,
                chhuti_private.clean_place(item -> 'city') as city,
                case when item ->> 'transport' in ('Flight','Train','Bus','Car','Ferry','Walk') then item ->> 'transport' else '' end as transport
            from jsonb_array_elements(coalesce(doc -> 'plan', '[]')) with ordinality as entry(item, nr) where nr <= 400) as days
        where n is not null order by n, nr) as cleaned;
    select coalesce(jsonb_agg(jsonb_build_object('place', place, 'day', day, 'time', at, 'minutes', minutes, 'by', how) order by nr), '[]') into stops from (
        select nr, chhuti_private.clean_place(item -> 'place') as place, coalesce(chhuti_private.whole(item -> 'day', 1, length), 0) as day,
            case when item ->> 'time' ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then item ->> 'time' else '' end as at,
            coalesce(chhuti_private.whole(item -> 'minutes', 1, 1440), 60) as minutes,
            case when item ->> 'by' in ('walk','car') then item ->> 'by' else '' end as how
        from jsonb_array_elements(doc -> 'stops') with ordinality as entry(item, nr) where nr <= 400) as cleaned
        where place is not null;
    if jsonb_array_length(stops) = 0 then return null; end if;
    return jsonb_strip_nulls(jsonb_build_object('v', 1, 'days', length, 'destination', chhuti_private.clean_place(doc -> 'destination'), 'plan', plan, 'stops', stops));
end;
$$;

-- Photos: <account>/<random id>.jpg in the public bucket "community".

insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
    values ('community', 'community', true, 512000, array['image/jpeg'])
    on conflict (id) do update set public = excluded.public, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

-- A name that was used in a post can't be filled again, or a reviewed photo could be swapped for another one.
create function chhuti_private.photo_fits(path text, who uuid) returns boolean
language sql stable security definer set search_path = ''
as $$
    select path ~ ('^' || who::text || '/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.jpg$')
        and exists (select from auth.users where id = who)
        and (select count(*) from storage.objects where bucket_id = 'community' and name like who::text || '/%') < 1000
        and not exists (select from chhuti_private.daily where user_id = who and kind = 'photo' and used_on = (now() at time zone 'UTC')::date and used >= 100)
        and not exists (select from public.chhuti_posts where photos @> array[path])
        and not exists (select from public.chhuti_profiles where avatar = path)
$$;
create function chhuti_private.may_add_photo(path text) returns boolean
language sql stable security definer set search_path = ''
as $$ select chhuti_private.photo_fits(path, (select auth.uid())) $$;
create policy chhuti_community_add on storage.objects for insert to authenticated
    with check (bucket_id = 'community' and chhuti_private.may_add_photo(name));

-- The policy is only asked when an upload starts. A slow upload, or one through an upload address made earlier, is written
-- by Storage's own role when it ends. So the same rules hold once more for the row itself, one upload at a time per person.
-- The wording makes Storage answer like for a policy.
create function chhuti_private.guard_photo() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare folder text := split_part(new.name, '/', 1); who uuid;
begin
    if folder ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then who := folder::uuid; end if;
    perform pg_advisory_xact_lock(hashtextextended('chhuti_photo:' || folder, 0));
    if who is null or not chhuti_private.photo_fits(new.name, who) or not chhuti_private.count_today(who, 'photo', 100) then
        raise exception using errcode = '42501', message = 'new row violates row-level security policy for table "objects"';
    end if;
    return new;
end;
$$;
create trigger chhuti_guard_community before insert on storage.objects for each row when (new.bucket_id = 'community') execute function chhuti_private.guard_photo();
-- Everyone sees a photo by its address. Listing and removing is for the person who added it.
create policy chhuti_community_list on storage.objects for select to authenticated
    using (bucket_id = 'community' and split_part(name, '/', 1) = (select auth.uid())::text);
create policy chhuti_community_remove on storage.objects for delete to authenticated
    using (bucket_id = 'community' and split_part(name, '/', 1) = (select auth.uid())::text);

create function chhuti_private.owns_photo(path text) returns boolean
language sql stable security definer set search_path = ''
as $$ select split_part(path, '/', 1) = (select auth.uid())::text and exists (select from storage.objects where bucket_id = 'community' and name = path) $$;

-- What the app shows

create function chhuti_private.person(who uuid, me uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', p.id, 'handle', p.handle, 'name', p.name, 'avatar', p.avatar,
        'followed', exists (select from public.chhuti_follows f where f.follower = me and f.followed = p.id))
    from public.chhuti_profiles p where p.id = who
$$;

create function chhuti_private.sees(p public.chhuti_posts, me uuid) returns boolean
language sql stable security definer set search_path = ''
as $$ select p.author = me or (p.status = 'live' and not chhuti_private.apart(p.author, me)) $$;

-- Everything a card shows. A trip's whole plan only comes with chhuti_post.
create function chhuti_private.card(p public.chhuti_posts, me uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', p.id, 'kind', p.kind, 'title', p.title, 'body', p.body, 'country', p.country, 'guide', p.guide, 'days', p.days,
        'stops', coalesce(jsonb_array_length(p.doc -> 'stops'), 0), 'photos', to_jsonb(p.photos), 'status', p.status,
        'reason', case when p.author = me then p.reason else '' end, 'likes', p.likes, 'saves', p.saves, 'comments', p.comments,
        'liked', exists (select from public.chhuti_likes l where l.user_id = me and l.post_id = p.id),
        'saved', exists (select from public.chhuti_saves s where s.user_id = me and s.post_id = p.id),
        'mine', p.author = me, 'at', p.created_at, 'author', chhuti_private.person(p.author, me))
$$;

create function chhuti_private.comment_card(c public.chhuti_comments, me uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', c.id, 'post', c.post_id, 'body', c.body, 'status', c.status, 'reason', case when c.author = me then c.reason else '' end,
        'mine', c.author = me, 'at', c.created_at, 'author', chhuti_private.person(c.author, me))
$$;

-- The post when this person may see it. Otherwise the answer is the same as for one that never existed.
create function chhuti_private.need_post(post uuid, me uuid) returns public.chhuti_posts
language plpgsql stable security definer set search_path = ''
as $$
declare found_post public.chhuti_posts;
begin
    select * into found_post from public.chhuti_posts where id = post;
    if not found or not chhuti_private.sees(found_post, me) then raise exception using errcode = 'PT404', message = 'post_not_found'; end if;
    return found_post;
end;
$$;

-- Counters follow the rows, also when an account or a post is deleted.
create function chhuti_private.count_change() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
    before integer := 0; after integer := 0; post uuid;
begin
    if tg_op <> 'INSERT' then before := 1; post := old.post_id; end if;
    if tg_op <> 'DELETE' then after := 1; post := new.post_id; end if;
    if tg_table_name = 'chhuti_comments' then
        if tg_op <> 'INSERT' then before := (old.status = 'live')::integer; end if;
        if tg_op <> 'DELETE' then after := (new.status = 'live')::integer; end if;
    end if;
    if before = after then return null; end if;
    if tg_table_name = 'chhuti_likes' then update public.chhuti_posts set likes = likes + after - before where id = post;
    elsif tg_table_name = 'chhuti_saves' then update public.chhuti_posts set saves = saves + after - before where id = post;
    else update public.chhuti_posts set comments = comments + after - before where id = post; end if;
    return null;
end;
$$;
create trigger chhuti_count after insert or delete on public.chhuti_likes for each row execute function chhuti_private.count_change();
create trigger chhuti_count after insert or delete on public.chhuti_saves for each row execute function chhuti_private.count_change();
create trigger chhuti_count after insert or delete or update of status on public.chhuti_comments for each row execute function chhuti_private.count_change();

create function chhuti_private.first_status() returns text
language sql stable security definer set search_path = ''
as $$ select case when review = 'off' then 'live' else 'review' end from chhuti_private.community_settings $$;

-- Cursors are "score_microseconds_id". The app only hands them back.
create function chhuti_private.cursor_of(score integer, at timestamptz, id uuid) returns text
language sql immutable set search_path = ''
as $$ select score || '_' || (extract(epoch from at) * 1000000)::bigint || '_' || id $$;

create function chhuti_private.read_cursor(value text, out score integer, out at timestamptz, out id uuid)
language plpgsql immutable set search_path = ''
as $$
begin
    if value is null then score := 2147483647; at := 'infinity'; id := 'ffffffff-ffff-ffff-ffff-ffffffffffff'; return; end if;
    if value !~ '^\d{1,9}_\d{1,16}_[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then raise exception using errcode = 'PT422', message = 'cursor_invalid'; end if;
    score := split_part(value, '_', 1)::integer;
    at := timestamptz 'epoch' + split_part(value, '_', 2)::bigint * interval '1 microsecond';
    id := split_part(value, '_', 3)::uuid;
end;
$$;

-- People

create function public.chhuti_profile(who uuid default null, handle text default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.caller();
    p public.chhuti_profiles;
begin
    if handle is not null then select * into p from public.chhuti_profiles x where x.handle = lower(btrim(chhuti_profile.handle));
    else select * into p from public.chhuti_profiles x where x.id = coalesce(who, me); end if;
    -- Not having made a profile yet is an ordinary answer for oneself.
    if p.id is null and who is null and handle is null then return null; end if;
    if p.id is null or chhuti_private.apart(p.id, me) then raise exception using errcode = 'PT404', message = 'profile_not_found'; end if;
    return chhuti_private.person(p.id, me) || jsonb_build_object('bio', p.bio, 'home', p.home, 'countries', to_jsonb(p.countries), 'mine', p.id = me, 'since', p.created_at,
        'followers', (select count(*) from public.chhuti_follows f where f.followed = p.id),
        'following', (select count(*) from public.chhuti_follows f where f.follower = p.id),
        'posts', (select count(*) from public.chhuti_posts x where x.author = p.id and (x.status = 'live' or p.id = me)),
        'travelling', (select jsonb_build_object('country', t.country, 'until', t.until) from public.chhuti_travelling t where t.user_id = p.id and t.until >= current_date));
end;
$$;

create function public.chhuti_save_profile(handle text, name text, bio text default '', home text default '', countries text[] default '{}', avatar text default null) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.caller();
    called text := lower(btrim(coalesce(handle, '')));
    shown text := chhuti_private.clean(name);
    about text := chhuti_private.clean(bio, true);
    lives text := chhuti_private.clean(home);
    been text[];
begin
    if called !~ '^[a-z0-9_]{3,20}$' then raise exception using errcode = 'PT422', message = 'handle_invalid'; end if;
    -- Nobody can pass for the app, its guide or its owner.
    if called ~ '^_*(astra|admin|official|support|moderator|system)' or replace(called, '_', '') ~ 'chhuti' then raise exception using errcode = 'PT409', message = 'handle_taken'; end if;
    if char_length(shown) not between 1 and 60 then raise exception using errcode = 'PT422', message = 'name_needed'; end if;
    if lower(regexp_replace(shown, '[^A-Za-z]', '', 'g')) ~ 'chhuti' or shown ~ 'ছুটি' then raise exception using errcode = 'PT409', message = 'name_taken'; end if;
    if char_length(about) > 300 or char_length(lives) > 60 then raise exception using errcode = 'PT422', message = 'text_too_long'; end if;
    select coalesce(array_agg(distinct c order by c), '{}') into been from unnest(countries) as c where c ~ '^[a-z][a-z-]{1,39}$';
    if cardinality(been) > 200 then raise exception using errcode = 'PT422', message = 'profile_invalid'; end if;
    if avatar is not null and not chhuti_private.owns_photo(avatar) then raise exception using errcode = 'PT422', message = 'photo_missing'; end if;
    perform chhuti_private.spend('profile', 30);
    insert into public.chhuti_profiles as p (id, handle, name, bio, home, countries, avatar) values (me, called, shown, about, lives, been, avatar)
        on conflict (id) do update set handle = excluded.handle, name = excluded.name, bio = excluded.bio, home = excluded.home, countries = excluded.countries, avatar = excluded.avatar;
    return public.chhuti_profile();
exception
    when unique_violation then raise exception using errcode = 'PT409', message = 'handle_taken';
end;
$$;

create function public.chhuti_follow(who uuid, follow boolean) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare me uuid := chhuti_private.member();
begin
    if not chhuti_follow.follow then delete from public.chhuti_follows where follower = me and followed = who; return false; end if;
    if who = me then raise exception using errcode = 'PT422', message = 'not_yourself'; end if;
    if not exists (select from public.chhuti_profiles where id = who) or chhuti_private.apart(who, me) then raise exception using errcode = 'PT404', message = 'profile_not_found'; end if;
    if exists (select from public.chhuti_follows where follower = me and followed = who) then return true; end if;
    perform chhuti_private.spend('follow', 100);
    insert into public.chhuti_follows(follower, followed) values (me, who) on conflict do nothing;
    return true;
end;
$$;

create function public.chhuti_people(who uuid, side text, cursor text default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    c record; found_rows jsonb;
begin
    if side not in ('followers','following') then raise exception using errcode = 'PT422', message = 'tab_invalid'; end if;
    if not exists (select from public.chhuti_profiles where id = who) or chhuti_private.apart(who, me) then raise exception using errcode = 'PT404', message = 'profile_not_found'; end if;
    select * into c from chhuti_private.read_cursor(cursor);
    select jsonb_agg(jsonb_build_object('person', chhuti_private.person(other, me), 'cursor', chhuti_private.cursor_of(0, created_at, other)) order by created_at desc, other desc) into found_rows from (
        select f.created_at, x.other from public.chhuti_follows f, lateral (select case when side = 'followers' then f.follower else f.followed end as other) x
        where (case when side = 'followers' then f.followed else f.follower end) = who and (f.created_at, x.other) < (c.at, c.id) and not chhuti_private.apart(x.other, me)
        order by f.created_at desc, x.other desc limit 51) as page;
    return jsonb_build_object('people', coalesce((select jsonb_agg(r -> 'person' order by n) from jsonb_array_elements(found_rows) with ordinality as e(r, n) where n <= 50), '[]'),
        'next', case when jsonb_array_length(found_rows) > 50 then found_rows -> 49 -> 'cursor' end);
end;
$$;

-- Neither of the two sees the other any more, and nobody is told.
create function public.chhuti_block(who uuid, block boolean) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare me uuid := chhuti_private.caller();
begin
    if not chhuti_block.block then delete from public.chhuti_blocks where blocker = me and blocked = who; return false; end if;
    if who = me then raise exception using errcode = 'PT422', message = 'not_yourself'; end if;
    if not exists (select from public.chhuti_profiles where id = who) then raise exception using errcode = 'PT404', message = 'profile_not_found'; end if;
    insert into public.chhuti_blocks(blocker, blocked) values (me, who) on conflict do nothing;
    delete from public.chhuti_follows where (follower = me and followed = who) or (follower = who and followed = me);
    return true;
end;
$$;

create function public.chhuti_blocked() returns jsonb
language sql stable security definer set search_path = ''
as $$
    select coalesce(jsonb_agg(chhuti_private.person(blocked, blocker) order by created_at desc), '[]') from public.chhuti_blocks
    where blocker = (select auth.uid()) and exists (select from public.chhuti_profiles where id = blocked)
$$;

-- Without a country it switches off. It also ends by itself, after 60 days at most. In Dhaka the date can be one ahead of ours.
create function public.chhuti_set_travelling(country text default null, until date default null) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare me uuid := chhuti_private.member();
begin
    delete from public.chhuti_travelling t where t.user_id = me or t.until < current_date;
    if country is null then return null; end if;
    if country !~ '^[a-z][a-z-]{1,39}$' or until is null or until not between current_date and current_date + 61 then
        raise exception using errcode = 'PT422', message = 'travelling_invalid';
    end if;
    perform chhuti_private.spend('travelling', 20);
    insert into public.chhuti_travelling(user_id, country, until) values (me, country, until)
        on conflict (user_id) do update set country = excluded.country, until = excluded.until;
    return jsonb_build_object('country', country, 'until', until);
end;
$$;

create function public.chhuti_travellers(country text) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare me uuid := chhuti_private.caller();
begin
    return (select coalesce(jsonb_agg(chhuti_private.person(user_id, me) || jsonb_build_object('until', until) order by until desc, user_id), '[]') from (
        select t.user_id, t.until from public.chhuti_travelling t
        where t.country = chhuti_travellers.country and t.until >= current_date and t.user_id <> me and not chhuti_private.apart(t.user_id, me)
        order by t.until desc, t.user_id limit 50) as page);
end;
$$;

-- Posts

-- The phone chooses the id, so sending the same post again after a lost answer doesn't publish it twice.
create function public.chhuti_publish(id uuid, kind text, title text default '', body text default '', country text default null, guide text default null,
    doc jsonb default null, photos text[] default '{}') returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.member();
    head text := chhuti_private.clean(title);
    words text := chhuti_private.clean(body, true);
    pictures text[] := coalesce(photos, '{}');
    plan jsonb;
    p public.chhuti_posts;
begin
    perform chhuti_private.one_at_a_time(id);
    select * into p from public.chhuti_posts x where x.id = chhuti_publish.id;
    if found then
        if p.author <> me then raise exception using errcode = 'PT409', message = 'post_taken'; end if;
        return chhuti_private.card(p, me);
    end if;
    if exists (select from chhuti_private.used_ids u where u.id = chhuti_publish.id) then raise exception using errcode = 'PT409', message = 'post_taken'; end if;
    if id is null or kind is null or kind not in ('trip','moment','tip') then raise exception using errcode = 'PT422', message = 'post_invalid'; end if;
    if char_length(head) > 120 or char_length(words) > 4000 then raise exception using errcode = 'PT422', message = 'text_too_long'; end if;
    if kind in ('trip','tip') and char_length(head) < 3 then raise exception using errcode = 'PT422', message = 'title_needed'; end if;
    if kind = 'tip' and words = '' or kind = 'moment' and words = '' and cardinality(pictures) = 0 then raise exception using errcode = 'PT422', message = 'text_needed'; end if;
    if country !~ '^[a-z][a-z-]{1,39}$' or guide !~ '^[a-z0-9-]{1,60}$' then raise exception using errcode = 'PT422', message = 'post_invalid'; end if;
    if cardinality(pictures) > 8 or cardinality(pictures) <> (select count(distinct x) from unnest(pictures) x) then raise exception using errcode = 'PT422', message = 'too_many_photos'; end if;
    if exists (select from unnest(pictures) x where x is null or not chhuti_private.owns_photo(x)) then raise exception using errcode = 'PT422', message = 'photo_missing'; end if;
    if kind = 'trip' then
        plan := chhuti_private.clean_trip(doc);
        if plan is null or octet_length(plan::text) > 262144 then raise exception using errcode = 'PT422', message = 'trip_invalid'; end if;
    end if;
    perform chhuti_private.spend('post', 10);
    insert into public.chhuti_posts(id, author, kind, title, body, country, guide, days, doc, photos, status)
        values (id, me, kind, head, words, country, guide, (plan ->> 'days')::integer, plan, pictures, chhuti_private.first_status()) returning * into p;
    return chhuti_private.card(p, me);
exception
    when unique_violation then raise exception using errcode = 'PT409', message = 'post_taken';
end;
$$;

create function public.chhuti_post(id uuid) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    p public.chhuti_posts := chhuti_private.need_post(id, me);
begin
    return chhuti_private.card(p, me) || jsonb_build_object('doc', p.doc);
end;
$$;

-- Answers with the photos that belonged to the post, for the phone to remove through the Storage API.
create function public.chhuti_delete_post(id uuid) returns text[]
language plpgsql security definer set search_path = ''
as $$
declare pictures text[];
begin
    delete from public.chhuti_posts p where p.id = chhuti_delete_post.id and p.author = chhuti_private.caller() returning p.photos into pictures;
    if not found then raise exception using errcode = 'PT404', message = 'post_not_found'; end if;
    return pictures;
end;
$$;

-- tab: latest, following, popular or saved. With [author] it is that person's own posts.
create function public.chhuti_feed(tab text default 'latest', country text default null, guide text default null, kind text default null, author uuid default null, cursor text default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
#variable_conflict use_column
declare
    me uuid := chhuti_private.caller();
    c record;
    page public.chhuti_posts[];
    size constant integer := 20;
    next_cursor text;
begin
    select * into c from chhuti_private.read_cursor(chhuti_feed.cursor);
    if tab = 'popular' then
        page := array(select p from public.chhuti_posts p where p.status = 'live' and (p.score, p.created_at, p.id) < (c.score, c.at, c.id)
            and (chhuti_feed.country is null or p.country = chhuti_feed.country) and (chhuti_feed.guide is null or p.guide = chhuti_feed.guide)
            and (chhuti_feed.kind is null or p.kind = chhuti_feed.kind) and (chhuti_feed.author is null or p.author = chhuti_feed.author) and chhuti_private.sees(p, me)
            order by p.score desc, p.created_at desc, p.id desc limit size + 1);
    elsif tab in ('latest','following') then
        page := array(select p from public.chhuti_posts p where (p.status = 'live' or p.author = me) and (p.created_at, p.id) < (c.at, c.id)
            and (tab = 'latest' or p.author = me or p.author in (select f.followed from public.chhuti_follows f where f.follower = me))
            and (chhuti_feed.country is null or p.country = chhuti_feed.country) and (chhuti_feed.guide is null or p.guide = chhuti_feed.guide)
            and (chhuti_feed.kind is null or p.kind = chhuti_feed.kind) and (chhuti_feed.author is null or p.author = chhuti_feed.author) and chhuti_private.sees(p, me)
            order by p.created_at desc, p.id desc limit size + 1);
    elsif tab = 'saved' then
        page := array(select p from public.chhuti_saves s join public.chhuti_posts p on p.id = s.post_id where s.user_id = me and (s.created_at, s.post_id) < (c.at, c.id)
            and (chhuti_feed.country is null or p.country = chhuti_feed.country) and (chhuti_feed.guide is null or p.guide = chhuti_feed.guide)
            and (chhuti_feed.kind is null or p.kind = chhuti_feed.kind) and chhuti_private.sees(p, me)
            order by s.created_at desc, s.post_id desc limit size + 1);
    else raise exception using errcode = 'PT422', message = 'tab_invalid'; end if;
    if cardinality(page) > size then
        select chhuti_private.cursor_of(case when tab = 'popular' then page[size].score else 0 end,
            case when tab = 'saved' then (select s.created_at from public.chhuti_saves s where s.user_id = me and s.post_id = page[size].id) else page[size].created_at end, page[size].id) into next_cursor;
    end if;
    return jsonb_build_object('posts', coalesce((select jsonb_agg(chhuti_private.card(page[i], me) order by i) from generate_subscripts(page, 1) i where i <= size), '[]'),
        'next', next_cursor);
end;
$$;

create function public.chhuti_like(post uuid, liked boolean) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    p public.chhuti_posts := chhuti_private.need_post(post, me);
begin
    if not chhuti_like.liked then delete from public.chhuti_likes where user_id = me and post_id = post;
    elsif not exists (select from public.chhuti_likes where user_id = me and post_id = post) then
        perform chhuti_private.spend('like', 500);
        insert into public.chhuti_likes(user_id, post_id) values (me, post) on conflict do nothing;
    end if;
    return (select jsonb_build_object('liked', chhuti_like.liked, 'likes', likes) from public.chhuti_posts where id = post);
end;
$$;

create function public.chhuti_save(post uuid, saved boolean) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    p public.chhuti_posts := chhuti_private.need_post(post, me);
begin
    if not chhuti_save.saved then delete from public.chhuti_saves where user_id = me and post_id = post;
    elsif not exists (select from public.chhuti_saves where user_id = me and post_id = post) then
        perform chhuti_private.spend('save', 500);
        insert into public.chhuti_saves(user_id, post_id) values (me, post) on conflict do nothing;
    end if;
    return (select jsonb_build_object('saved', chhuti_save.saved, 'saves', saves) from public.chhuti_posts where id = post);
end;
$$;

create function public.chhuti_comment(id uuid, post uuid, body text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.member();
    p public.chhuti_posts := chhuti_private.need_post(post, me);
    words text := chhuti_private.clean(body, true);
    c public.chhuti_comments;
begin
    perform chhuti_private.one_at_a_time(id);
    select * into c from public.chhuti_comments x where x.id = chhuti_comment.id;
    if found then
        if c.author <> me then raise exception using errcode = 'PT409', message = 'comment_taken'; end if;
        return chhuti_private.comment_card(c, me);
    end if;
    if exists (select from chhuti_private.used_ids u where u.id = chhuti_comment.id) then raise exception using errcode = 'PT409', message = 'comment_taken'; end if;
    if id is null or words = '' then raise exception using errcode = 'PT422', message = 'text_needed'; end if;
    if char_length(words) > 1000 then raise exception using errcode = 'PT422', message = 'text_too_long'; end if;
    if p.status <> 'live' then raise exception using errcode = 'PT409', message = 'post_not_live'; end if;
    perform chhuti_private.spend('comment', 60);
    insert into public.chhuti_comments(id, post_id, author, body, status) values (id, post, me, words, chhuti_private.first_status()) returning * into c;
    return chhuti_private.comment_card(c, me);
exception
    when unique_violation then raise exception using errcode = 'PT409', message = 'comment_taken';
end;
$$;

-- Newest first, 30 at a time.
create function public.chhuti_comments(post uuid, cursor text default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    p public.chhuti_posts := chhuti_private.need_post(post, me);
    at_cursor record; found_rows jsonb;
begin
    select * into at_cursor from chhuti_private.read_cursor(cursor);
    select jsonb_agg(jsonb_build_object('card', chhuti_private.comment_card(c, me), 'cursor', chhuti_private.cursor_of(0, c.created_at, c.id)) order by c.created_at desc, c.id desc) into found_rows from (
        select * from public.chhuti_comments x where x.post_id = post and (x.created_at, x.id) < (at_cursor.at, at_cursor.id)
            and (x.author = me or x.status = 'live' and not chhuti_private.apart(x.author, me))
        order by x.created_at desc, x.id desc limit 31) as c;
    return jsonb_build_object('comments', coalesce((select jsonb_agg(r -> 'card' order by n) from jsonb_array_elements(found_rows) with ordinality as e(r, n) where n <= 30), '[]'),
        'next', case when jsonb_array_length(found_rows) > 30 then found_rows -> 29 -> 'cursor' end);
end;
$$;

-- For whoever wrote it, and for the person under whose post it stands.
create function public.chhuti_delete_comment(id uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare me uuid := chhuti_private.caller();
begin
    delete from public.chhuti_comments c where c.id = chhuti_delete_comment.id
        and (c.author = me or exists (select from public.chhuti_posts p where p.id = c.post_id and p.author = me));
    if not found then raise exception using errcode = 'PT404', message = 'comment_not_found'; end if;
    return true;
end;
$$;

create function public.chhuti_search(words text) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    me uuid := chhuti_private.caller();
    needles text[] := array(select '%' || regexp_replace(w, '([\\%_])', '\\\1', 'g') || '%' from
        unnest(string_to_array(lower(ltrim(left(chhuti_private.clean(chhuti_search.words), 100), '@#')), ' ')) as w where w <> '' limit 6);
begin
    if cardinality(needles) = 0 then return jsonb_build_object('people', '[]'::jsonb, 'posts', '[]'::jsonb); end if;
    return jsonb_build_object(
        'people', (select coalesce(jsonb_agg(chhuti_private.person(x.id, me)), '[]') from (select p.id from public.chhuti_profiles p
            where lower(p.handle || ' ' || p.name) like all (needles) and not chhuti_private.apart(p.id, me) order by char_length(p.handle), p.id limit 10) x),
        'posts', (select coalesce(jsonb_agg(chhuti_private.card(x, me) order by x.score desc, x.created_at desc), '[]') from (select * from public.chhuti_posts p
            where p.status = 'live' and lower(p.title || ' ' || p.body || ' ' || coalesce(p.country, '') || ' ' || coalesce(p.guide, '')
                || ' ' || coalesce(jsonb_path_query_array(p.doc, '$.stops[*].place.name')::text, '')) like all (needles) and chhuti_private.sees(p, me)
            order by p.score desc, p.created_at desc limit 20) x));
end;
$$;

-- Three different people hide a post or a comment until somebody has looked at it. The reporter isn't told how many there were.
create function public.chhuti_report(kind text, id uuid, reason text, note text default '') returns boolean
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    me uuid := chhuti_private.caller();
    c public.chhuti_comments; whose uuid;
begin
    if reason is null or reason not in ('spam','rude','unsafe','private','false','other') or char_length(coalesce(note, '')) > 500 then raise exception using errcode = 'PT422', message = 'report_invalid'; end if;
    if kind = 'post' then whose := (chhuti_private.need_post(id, me)).author;
    elsif kind = 'comment' then
        select * into c from public.chhuti_comments x where x.id = chhuti_report.id;
        if not found or c.author <> me and (c.status <> 'live' or chhuti_private.apart(c.author, me)) then raise exception using errcode = 'PT404', message = 'comment_not_found'; end if;
        perform chhuti_private.need_post(c.post_id, me);
        whose := c.author;
    elsif kind = 'person' then
        select x.id into whose from public.chhuti_profiles x where x.id = chhuti_report.id;
        if not found or chhuti_private.apart(id, me) then raise exception using errcode = 'PT404', message = 'profile_not_found'; end if;
    else raise exception using errcode = 'PT422', message = 'report_invalid'; end if;
    if whose = me then raise exception using errcode = 'PT422', message = 'not_yourself'; end if;
    if exists (select from public.chhuti_reports r where r.reporter = me and r.kind = chhuti_report.kind and r.target = id) then return true; end if;
    perform chhuti_private.spend('report', 20);
    -- One at a time per target, so two reports that arrive together are both counted.
    perform pg_advisory_xact_lock(hashtextextended('chhuti_report:' || id::text, 0));
    insert into public.chhuti_reports(reporter, kind, target, reason, note) values (me, kind, id, reason, chhuti_private.clean(note, true)) on conflict do nothing;
    if (select count(*) from public.chhuti_reports r where r.kind = chhuti_report.kind and r.target = id and not r.handled) >= 3 then
        if kind = 'post' then update public.chhuti_posts x set status = 'hidden' where x.id = chhuti_report.id and x.status = 'live';
        elsif kind = 'comment' then update public.chhuti_comments x set status = 'hidden' where x.id = chhuti_report.id and x.status = 'live'; end if;
    end if;
    return true;
end;
$$;

create function chhuti_private.forget_reports() returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    delete from public.chhuti_reports where target = old.id and kind = tg_argv[0];
    if tg_argv[0] <> 'person' then insert into chhuti_private.used_ids(id) values (old.id) on conflict (id) do update set at = now(); end if;
    return null;
end;
$$;
create trigger chhuti_forget_reports after delete on public.chhuti_posts for each row execute function chhuti_private.forget_reports('post');
create trigger chhuti_forget_reports after delete on public.chhuti_comments for each row execute function chhuti_private.forget_reports('comment');
create trigger chhuti_forget_reports after delete on public.chhuti_profiles for each row execute function chhuti_private.forget_reports('person');

-- Review, for the server's own key only. The text in the answer was written by strangers.

create function public.chhuti_review_get(kind text, id uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('kind', 'post', 'id', p.id, 'author', p.author, 'status', p.status, 'type', p.kind, 'title', p.title, 'body', p.body, 'photos', to_jsonb(p.photos),
        -- Everything in the plan that readers see, each once.
        'words', (select coalesce(jsonb_agg(distinct w), '[]') from (values ('$.plan[*].title'), ('$.plan[*].city.name'), ('$.plan[*].city.area'), ('$.stops[*].place.name'),
            ('$.stops[*].place.area'), ('$.destination.name'), ('$.destination.area')) as at(path), jsonb_path_query(p.doc, at.path::jsonpath) as w where w <> '""'),
        'reports', (select coalesce(jsonb_agg(r.reason), '[]') from public.chhuti_reports r where r.kind = 'post' and r.target = p.id and not r.handled))
    from public.chhuti_posts p where chhuti_review_get.kind = 'post' and p.id = chhuti_review_get.id
    union all
    select jsonb_build_object('kind', 'comment', 'id', c.id, 'author', c.author, 'status', c.status, 'type', 'comment', 'title', '', 'body', c.body, 'photos', '[]'::jsonb, 'words', '[]'::jsonb,
        'reports', (select coalesce(jsonb_agg(r.reason), '[]') from public.chhuti_reports r where r.kind = 'comment' and r.target = c.id and not r.handled))
    from public.chhuti_comments c where chhuti_review_get.kind = 'comment' and c.id = chhuti_review_get.id
$$;

-- "live" also settles the reports so far. Three new people would have to report it again.
create function public.chhuti_review_set(kind text, id uuid, status text, reason text default '') returns boolean
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare changed boolean;
begin
    if kind is null or kind not in ('post','comment') or status is null or status not in ('live','blocked','hidden') then raise exception using errcode = 'PT422', message = 'review_invalid'; end if;
    if kind = 'post' then update public.chhuti_posts x set status = chhuti_review_set.status, reason = left(chhuti_private.clean(chhuti_review_set.reason), 300) where x.id = chhuti_review_set.id;
    else update public.chhuti_comments x set status = chhuti_review_set.status, reason = left(chhuti_private.clean(chhuti_review_set.reason), 300) where x.id = chhuti_review_set.id; end if;
    changed := found;
    if status in ('live','blocked') then update public.chhuti_reports r set handled = true where r.kind = chhuti_review_set.kind and r.target = chhuti_review_set.id; end if;
    return changed;
end;
$$;

-- What still waits, oldest first, for a scheduled job.
create function public.chhuti_review_waiting(most integer default 20) returns table(kind text, id uuid)
language sql stable security definer set search_path = ''
as $$
    select w.kind, w.id from (
        select 'post' as kind, p.id, p.created_at from public.chhuti_posts p where p.status in ('review','hidden')
        union all select 'comment', c.id, c.created_at from public.chhuti_comments c where c.status in ('review','hidden')) as w
    order by w.created_at limit least(greatest(most, 1), 200)
$$;

revoke all on all functions in schema chhuti_private from public;
grant execute on function chhuti_private.may_add_photo(text) to authenticated;
do $$
declare f regprocedure;
begin
    foreach f in array array[
        'public.chhuti_profile(uuid,text)', 'public.chhuti_save_profile(text,text,text,text,text[],text)', 'public.chhuti_follow(uuid,boolean)',
        'public.chhuti_people(uuid,text,text)', 'public.chhuti_block(uuid,boolean)', 'public.chhuti_blocked()', 'public.chhuti_set_travelling(text,date)',
        'public.chhuti_travellers(text)', 'public.chhuti_publish(uuid,text,text,text,text,text,jsonb,text[])', 'public.chhuti_post(uuid)', 'public.chhuti_delete_post(uuid)',
        'public.chhuti_feed(text,text,text,text,uuid,text)', 'public.chhuti_like(uuid,boolean)', 'public.chhuti_save(uuid,boolean)', 'public.chhuti_comment(uuid,uuid,text)',
        'public.chhuti_comments(uuid,text)', 'public.chhuti_delete_comment(uuid)', 'public.chhuti_search(text)', 'public.chhuti_report(text,uuid,text,text)']::regprocedure[]
    loop
        execute format('revoke all on function %s from public, anon', f);
        execute format('grant execute on function %s to authenticated', f);
    end loop;
    foreach f in array array['public.chhuti_review_get(text,uuid)', 'public.chhuti_review_set(text,uuid,text,text)', 'public.chhuti_review_waiting(integer)']::regprocedure[] loop
        execute format('revoke all on function %s from public, anon, authenticated', f);
        execute format('grant execute on function %s to service_role', f);
    end loop;
end $$;
