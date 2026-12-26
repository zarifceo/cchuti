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
