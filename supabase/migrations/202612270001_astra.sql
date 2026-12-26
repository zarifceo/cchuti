-- Astra, the AI guide. Only the Edge Function reaches these functions, with the service role. A phone can neither spend
-- somebody else's share nor give itself more. No question, answer or trip is stored here, only counts and costs.

-- One row. To stop every AI call at once: update chhuti_private.astra_settings set enabled = false;
create table chhuti_private.astra_settings (
    only_row boolean primary key default true check (only_row),
    enabled boolean not null default true,
    -- Millionths of a US dollar for everybody together in one UTC day. 3000000 is $3.
    daily_budget bigint not null default 3000000 check (daily_budget >= 0),
    actions integer not null default 60 check (actions >= 0),
    plans integer not null default 12 check (plans >= 0),
    scans integer not null default 25 check (scans >= 0),
    reviews integer not null default 60 check (reviews >= 0),
    per_minute integer not null default 8 check (per_minute >= 0),
    -- Failed answers that did cost money are given back this often a day. More looks like failing on purpose.
    give_backs integer not null default 10 check (give_backs >= 0)
);
insert into chhuti_private.astra_settings default values;

-- [person] is empty for scheduled reviews, and becomes empty when an account is deleted, so that deleting an account
-- removes the link to the person without giving the day's money back.
create table chhuti_private.astra_usage (
    id uuid primary key default gen_random_uuid(),
    person uuid references auth.users(id) on delete set null,
    action text not null check (action in ('plan','match','guide','check','import','receipt','place','read','phrases','recap','review')),
    files boolean not null default false,
    day date not null,
    at timestamptz not null default now(),
    -- False once an attempt that failed was given back.
    counted boolean not null default true,
    settled boolean not null default false,
    -- The most it may cost until it is settled, then what it did cost.
    cost bigint not null check (cost >= 0),
    input_tokens integer not null default 0,
    output_tokens integer not null default 0,
    cache_read_tokens integer not null default 0,
    cache_write_tokens integer not null default 0
);
create index astra_usage_day on chhuti_private.astra_usage(day);
create index astra_usage_person on chhuti_private.astra_usage(person, day);

alter table chhuti_private.astra_settings enable row level security;
alter table chhuti_private.astra_usage enable row level security;
revoke all on chhuti_private.astra_settings, chhuti_private.astra_usage from public, anon, authenticated;

-- What this person may still do today.
create function chhuti_private.astra_left(who uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object(
        'actions', greatest(0, s.actions - count(u.id) filter (where u.action <> 'review')),
        'plans', greatest(0, least(s.plans - count(u.id) filter (where u.action = 'plan'), s.actions - count(u.id) filter (where u.action <> 'review'))),
        'scans', greatest(0, least(s.scans - count(u.id) filter (where u.files), s.actions - count(u.id) filter (where u.action <> 'review'))))
    from chhuti_private.astra_settings s
    left join chhuti_private.astra_usage u on u.person = who and u.day = (now() at time zone 'UTC')::date and u.counted
    group by s.only_row, s.actions, s.plans, s.scans;
$$;

-- Takes one action from the person's share and sets money aside before the model is asked.
create function public.chhuti_astra_reserve(person uuid, action text, files boolean, most bigint) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    today date := (now() at time zone 'UTC')::date;
    rules chhuti_private.astra_settings%rowtype;
    available jsonb;
    made uuid;
begin
    select * into rules from chhuti_private.astra_settings;
    if not found or not rules.enabled then raise exception using errcode = 'PT503', message = 'switched_off'; end if;
    -- One at a time, so that requests arriving together can't all pass the same count.
    perform pg_advisory_xact_lock(hashtextextended('chhuti_astra', 0));
    if person is not null then
        if (select count(*) from chhuti_private.astra_usage u where u.person = person and u.at > now() - interval '1 minute') >= rules.per_minute then
            raise exception using errcode = 'PT429', message = 'slow_down';
        end if;
        if action = 'review' then
            if (select count(*) from chhuti_private.astra_usage u where u.person = person and u.day = today and u.action = 'review' and u.counted) >= rules.reviews then
                raise exception using errcode = 'PT429', message = 'daily_limit', detail = 'reviews';
            end if;
        else
            available := chhuti_private.astra_left(person);
            if (available->>'actions')::integer < 1 then raise exception using errcode = 'PT429', message = 'daily_limit', detail = 'actions'; end if;
            if action = 'plan' and (available->>'plans')::integer < 1 then raise exception using errcode = 'PT429', message = 'daily_limit', detail = 'plans'; end if;
            if files and (available->>'scans')::integer < 1 then raise exception using errcode = 'PT429', message = 'daily_limit', detail = 'scans'; end if;
        end if;
    end if;
    if (select coalesce(sum(u.cost), 0) from chhuti_private.astra_usage u where u.day = today) + most > rules.daily_budget then
        raise exception using errcode = 'PT429', message = 'budget_reached';
    end if;
    delete from chhuti_private.astra_usage u where u.day < today - 60;
    insert into chhuti_private.astra_usage as u (person, action, files, day, cost) values (person, action, files, today, most) returning u.id into made;
    return jsonb_build_object('id', made, 'left', chhuti_private.astra_left(person));
end;
$$;

-- Records what a call did cost. [give_back] returns the action to the person when no usable answer came.
create function public.chhuti_astra_settle(id uuid, give_back boolean, cost bigint, input integer, output integer, cache_read integer, cache_write integer) returns jsonb
language plpgsql security definer set search_path = ''
as $$
#variable_conflict use_variable
declare
    who uuid;
    given integer;
begin
    -- The same lock as in reserve, so that failures arriving together can't all be the last one given back.
    perform pg_advisory_xact_lock(hashtextextended('chhuti_astra', 0));
    if give_back and cost > 0 then
        select count(*) into given from chhuti_private.astra_usage u join chhuti_private.astra_usage mine on mine.person = u.person and mine.day = u.day
            where mine.id = id and not u.counted and u.cost > 0;
        give_back := given < (select s.give_backs from chhuti_private.astra_settings s);
    end if;
    update chhuti_private.astra_usage u set settled = true, counted = not give_back, cost = greatest(0, cost),
        input_tokens = input, output_tokens = output, cache_read_tokens = cache_read, cache_write_tokens = cache_write
        where u.id = id and not u.settled returning u.person into who;
    if not found then raise exception using errcode = 'PT409', message = 'already_settled'; end if;
    return chhuti_private.astra_left(who);
end;
$$;

-- The model key, for projects that keep it in Vault instead of among the function's secrets. Null when there is none.
create function public.chhuti_astra_key() returns text
language plpgsql stable security definer set search_path = ''
as $$
declare found_key text;
begin
    if to_regclass('vault.decrypted_secrets') is null then return null; end if;
    execute 'select decrypted_secret from vault.decrypted_secrets where name = $1 limit 1' into found_key using 'ANTHROPIC_API_KEY';
    return nullif(btrim(found_key), '');
exception when insufficient_privilege or undefined_column then return null;
end;
$$;

revoke all on function chhuti_private.astra_left(uuid) from public, anon, authenticated;
revoke all on function public.chhuti_astra_reserve(uuid, text, boolean, bigint) from public, anon, authenticated;
revoke all on function public.chhuti_astra_settle(uuid, boolean, bigint, integer, integer, integer, integer) from public, anon, authenticated;
revoke all on function public.chhuti_astra_key() from public, anon, authenticated;
grant execute on function public.chhuti_astra_reserve(uuid, text, boolean, bigint) to service_role;
grant execute on function public.chhuti_astra_settle(uuid, boolean, bigint, integer, integer, integer, integer) to service_role;
grant execute on function public.chhuti_astra_key() to service_role;
