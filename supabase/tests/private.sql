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
-- Community, trip chat and album: who may call what, and a short walk through each.
begin;
insert into auth.users(id) values ('11111111-1111-4111-8111-111111111111'), ('22222222-2222-4222-8222-222222222222');
do $$
declare f record; t record;
begin
    for f in select p.oid, p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and p.proname like 'chhuti\_%' loop
        assert not has_function_privilege('anon', f.oid, 'execute'), f.proname;
        assert (select proconfig @> array['search_path=""'] from pg_proc where oid = f.oid), f.proname;
        if f.proname in ('chhuti_review_get','chhuti_review_set','chhuti_review_waiting','chhuti_orphans') then
            assert not has_function_privilege('authenticated', f.oid, 'execute') and has_function_privilege('service_role', f.oid, 'execute'), f.proname;
        end if;
    end loop;
    for t in select c.oid, c.relname, c.relrowsecurity from pg_class c join pg_namespace n on n.oid = c.relnamespace where c.relkind = 'r' and n.nspname in ('public','chhuti_private') loop
        assert t.relrowsecurity, t.relname;
        assert not has_table_privilege('anon', t.oid, 'select,insert,update,delete'), t.relname;
    end loop;
end $$;
set local role authenticated;
set local request.jwt.claim.sub = '11111111-1111-4111-8111-111111111111';
insert into storage.objects(bucket_id, name, owner_id) values ('community', '11111111-1111-4111-8111-111111111111/33333333-3333-4333-8333-333333333333.jpg', '11111111-1111-4111-8111-111111111111');
do $$
declare post jsonb;
begin
    assert public.chhuti_profile() is null;
    perform public.chhuti_save_profile('rafi', 'Rafi');
    post := public.chhuti_publish('44444444-4444-4444-8444-444444444444', 'trip', 'Two days', '', 'thailand', null,
        '{"days":2,"memo":"private","plan":[{"day":1,"title":"Beach","notes":"private"}],"stops":[{"day":1,"notes":"private","place":{"name":"Railay","area":"","lat":8,"lon":98.8}}]}',
        array['11111111-1111-4111-8111-111111111111/33333333-3333-4333-8333-333333333333.jpg']);
    assert post ->> 'status' = 'review';
    assert public.chhuti_post('44444444-4444-4444-8444-444444444444')::text !~ 'private';
    begin
        insert into storage.objects(bucket_id, name) values ('community', '22222222-2222-4222-8222-222222222222/33333333-3333-4333-8333-333333333333.jpg');
        assert false, 'a photo in somebody else''s folder';
    exception when insufficient_privilege then null; end;
    begin
        insert into storage.objects(bucket_id, name) values ('community', '11111111-1111-4111-8111-111111111111/33333333-3333-4333-8333-333333333333.jpg') on conflict (bucket_id, name) do update set created_at = now();
        assert false, 'a photo of a post swapped';
    exception when insufficient_privilege then null; end;
    perform public.chhuti_share_trip('55555555-5555-4555-8555-555555555555', '{"id":"1","name":"Week","travellers":[],"startDate":"2027-02-01","endDate":"2027-02-02"}', 'Rafi');
    assert (public.chhuti_send('55555555-5555-4555-8555-555555555555', gen_random_uuid(), 'hi') ->> 'seq')::integer = 1;
end $$;
set local request.jwt.claim.sub = '22222222-2222-4222-8222-222222222222';
do $$ begin
    assert jsonb_array_length(public.chhuti_feed() -> 'posts') = 0;
    assert (select count(*) from storage.objects) = 0;
    begin perform public.chhuti_messages_since('55555555-5555-4555-8555-555555555555'); assert false; exception when sqlstate 'PT404' then null; end;
end $$;
reset role;
-- Storage itself writes the row when an upload ends, and no policy applies to it.
do $$ begin
    insert into storage.objects(bucket_id, name) values ('community', '11111111-1111-4111-8111-111111111111/33333333-3333-4333-8333-333333333333.jpg') on conflict (bucket_id, name) do update set created_at = now();
    assert false, 'a photo of a post swapped by Storage';
exception when insufficient_privilege then null; end $$;
do $$ begin
    insert into storage.objects(bucket_id, name, owner_id) values ('album', '55555555-5555-4555-8555-555555555555/33333333-3333-4333-8333-333333333333.jpg', '22222222-2222-4222-8222-222222222222');
    assert false, 'a stranger in the album';
exception when insufficient_privilege then null; end $$;
set local role service_role;
do $$ begin
    assert public.chhuti_review_set('post', '44444444-4444-4444-8444-444444444444', 'live');
    assert not exists (select from public.chhuti_orphans());
end $$;
reset role;
set local role authenticated;
do $$ begin assert jsonb_array_length(public.chhuti_feed() -> 'posts') = 1; end $$;
set local request.jwt.claim.sub = '11111111-1111-4111-8111-111111111111';
do $$ begin assert public.chhuti_delete_account(); end $$;
reset role;
do $$ begin
    assert (select count(*) from public.chhuti_posts) + (select count(*) from public.chhuti_messages) + (select count(*) from public.chhuti_profiles) = 0;
    assert (select count(*) from public.chhuti_orphans()) = 1;
end $$;
rollback;
