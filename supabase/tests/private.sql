-- Run against an isolated PostgreSQL test database with the migration applied.
begin;
insert into auth.users(id) values ('11111111-1111-4111-8111-111111111111'), ('22222222-2222-4222-8222-222222222222');
set local role authenticated;
set local request.jwt.claim.sub = '11111111-1111-4111-8111-111111111111';
do $$ begin
    assert not has_function_privilege('anon','public.chhuti_place_quota()','execute');
    for i in 1..20 loop assert public.chhuti_place_quota(); end loop;
    assert not public.chhuti_place_quota();
end $$;
insert into public.chhuti_backups(payload)
    values ('{"id":"one","name":"Week","travellers":[],"startDate":"2027-02-01","endDate":"2027-02-02"}');
do $$ begin
    assert (select count(*) from public.chhuti_backups) = 1;
    assert not has_table_privilege('anon','public.chhuti_backups','select');
    assert not has_table_privilege('authenticated','public.chhuti_backups','update');
    assert not has_column_privilege('authenticated','public.chhuti_backups','owner_id','insert');
end $$;
set local request.jwt.claim.sub = '22222222-2222-4222-8222-222222222222';
select public.chhuti_place_quota();
do $$ begin
    assert (select count(*) from public.chhuti_backups) = 0;
    delete from public.chhuti_backups;
    assert not found;
end $$;
set local request.jwt.claim.sub = '11111111-1111-4111-8111-111111111111';
do $$ begin
    delete from public.chhuti_backups;
    assert found;
end $$;
insert into public.chhuti_backups(payload) values ('{"id":"one","name":"Week","travellers":[],"startDate":"2027-02-01","endDate":"2027-02-02"}');
do $$ begin
    assert not has_function_privilege('anon','public.chhuti_delete_account()','execute');
    assert public.chhuti_delete_account();
end $$;
reset role;
do $$ begin
    assert (select count(*) from public.chhuti_backups) = 0;
    assert (select count(*) from auth.users) = 1;
    assert exists (select from auth.users where id = '22222222-2222-4222-8222-222222222222');
end $$;
rollback;

-- Astra: only the server spends and settles, and the limits hold.
begin;
insert into auth.users(id) values ('11111111-1111-4111-8111-111111111111'), ('22222222-2222-4222-8222-222222222222');
do $$
declare f text;
begin
    foreach f in array array['public.chhuti_astra_reserve(uuid,text,boolean,bigint)', 'public.chhuti_astra_settle(uuid,boolean,bigint,integer,integer,integer,integer)', 'public.chhuti_astra_key()'] loop
        assert not has_function_privilege('anon', f, 'execute'), f;
        assert not has_function_privilege('authenticated', f, 'execute'), f;
        assert has_function_privilege('service_role', f, 'execute'), f;
    end loop;
    assert not has_table_privilege('authenticated','chhuti_private.astra_usage','select');
    assert not has_table_privilege('authenticated','chhuti_private.astra_settings','select');
end $$;
insert into vault.decrypted_secrets(name, decrypted_secret) values ('OTHER', 'no'), ('ANTHROPIC_API_KEY', ' stand-in ');
set local role service_role;
do $$
declare
    one uuid := '11111111-1111-4111-8111-111111111111';
    two uuid := '22222222-2222-4222-8222-222222222222';
    said text;
    why text;
    made jsonb;
begin
    assert public.chhuti_astra_key() = 'stand-in';
    made := public.chhuti_astra_reserve(one, 'plan', false, 5000);
    assert made->'left' = '{"actions":59,"plans":11,"scans":25}', made::text;
    assert public.chhuti_astra_settle((made->>'id')::uuid, true, 120, 1, 2, 3, 4) = '{"actions":60,"plans":12,"scans":25}';
    begin
        perform public.chhuti_astra_settle((made->>'id')::uuid, true, 0, 0, 0, 0, 0);
        assert false, 'A call is settled once';
    exception when sqlstate 'PT409' then null; end;
    for i in 1..7 loop perform public.chhuti_astra_reserve(one, 'import', true, 10); end loop;
    begin
        perform public.chhuti_astra_reserve(one, 'guide', false, 10);
        assert false, 'The ninth in a minute has to wait';
    exception when sqlstate 'PT429' then get stacked diagnostics said = message_text; assert said = 'slow_down', said; end;
    -- Somebody else is not affected.
    assert public.chhuti_astra_reserve(two, 'read', true, 10)->'left' = '{"actions":59,"plans":12,"scans":24}';
    begin
        perform public.chhuti_astra_reserve(two, 'guide', false, 3000000);
        assert false, 'The day has a budget';
    exception when sqlstate 'PT429' then get stacked diagnostics said = message_text; assert said = 'budget_reached', said; end;
end $$;
reset role;
update chhuti_private.astra_usage set at = now() - interval '2 minutes';
insert into chhuti_private.astra_usage(person, action, day, at, cost, settled)
    select '11111111-1111-4111-8111-111111111111', 'plan', (now() at time zone 'UTC')::date, now() - interval '1 hour', 1, true from generate_series(1, 12);
do $$
declare said text; why text;
begin
    begin
        perform public.chhuti_astra_reserve('11111111-1111-4111-8111-111111111111', 'plan', false, 10);
        assert false, 'Twelve plans a day';
    exception when sqlstate 'PT429' then get stacked diagnostics said = message_text, why = pg_exception_detail; assert said = 'daily_limit' and why = 'plans', why; end;
    update chhuti_private.astra_settings set scans = 7;
    begin
        perform public.chhuti_astra_reserve('11111111-1111-4111-8111-111111111111', 'receipt', true, 10);
        assert false, 'File scans have their own limit';
    exception when sqlstate 'PT429' then get stacked diagnostics why = pg_exception_detail; assert why = 'scans', why; end;
    update chhuti_private.astra_settings set actions = 19;
    begin
        perform public.chhuti_astra_reserve('11111111-1111-4111-8111-111111111111', 'guide', false, 10);
        assert false, 'So have all actions together';
    exception when sqlstate 'PT429' then get stacked diagnostics why = pg_exception_detail; assert why = 'actions', why; end;
    -- Moderation doesn't take from what a person may ask Astra.
    perform public.chhuti_astra_reserve('11111111-1111-4111-8111-111111111111', 'review', false, 10);
    perform public.chhuti_astra_reserve(null, 'review', false, 10);
    update chhuti_private.astra_settings set enabled = false;
    begin
        perform public.chhuti_astra_reserve('22222222-2222-4222-8222-222222222222', 'guide', false, 10);
        assert false, 'The switch stops everybody';
    exception when sqlstate 'PT503' then get stacked diagnostics said = message_text; assert said = 'switched_off', said; end;
    -- A deleted account leaves its cost behind but not its name.
    delete from auth.users where id = '11111111-1111-4111-8111-111111111111';
    assert (select count(*) from chhuti_private.astra_usage where person = '11111111-1111-4111-8111-111111111111') = 0;
    assert (select count(*) from chhuti_private.astra_usage) = 23, (select count(*) from chhuti_private.astra_usage)::text;
end $$;
rollback;

-- Astra: a person who makes answers fail on purpose can't ask forever.
begin;
insert into auth.users(id) values ('11111111-1111-4111-8111-111111111111');
set local role service_role;
do $$
declare me uuid := '11111111-1111-4111-8111-111111111111'; made jsonb; left_now jsonb;
begin
    -- An outage costs nothing, so it is always given back.
    for i in 1..8 loop
        made := public.chhuti_astra_reserve(me, 'place', false, 10);
        left_now := public.chhuti_astra_settle((made->>'id')::uuid, true, 0, 0, 0, 0, 0);
    end loop;
    assert (left_now->>'actions')::integer = 60, left_now::text;
end $$;
reset role;
update chhuti_private.astra_settings set per_minute = 100;
set local role service_role;
do $$
declare me uuid := '11111111-1111-4111-8111-111111111111'; made jsonb; left_now jsonb;
begin
    for i in 1..14 loop
        made := public.chhuti_astra_reserve(me, 'plan', false, 10);
        left_now := public.chhuti_astra_settle((made->>'id')::uuid, true, 9000, 1, 1, 0, 0);
    end loop;
    assert left_now = '{"actions":56,"plans":8,"scans":25}', left_now::text;
end $$;
reset role;
rollback;
