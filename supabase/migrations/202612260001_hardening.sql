-- The app lists the latest 100 backups, so nobody can store more than they can see and delete.
create function public.chhuti_backup_limit() returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    -- Serialises one account's uploads, so two phones can't both pass the count.
    perform pg_advisory_xact_lock(hashtextextended('chhuti_backups:' || new.owner_id::text, 0));
    if (select count(*) from public.chhuti_backups where owner_id = new.owner_id) >= 100 then
        raise exception using errcode = 'PT409', message = 'backup_limit';
    end if;
    return new;
end;
$$;
revoke all on function public.chhuti_backup_limit() from public, anon, authenticated;
create trigger chhuti_backup_limit before insert on public.chhuti_backups
    for each row execute function public.chhuti_backup_limit();

-- Supabase's own helper runs from an event trigger. Nobody needs to call it through the API.
do $$ begin
    if to_regprocedure('public.rls_auto_enable()') is not null then
        execute 'revoke all on function public.rls_auto_enable() from public, anon, authenticated';
    end if;
end $$;
