-- No target id is accepted. Backups cascade from the authenticated user.
create function public.chhuti_delete_account() returns boolean
language plpgsql security definer set search_path = ''
as $$
begin
    delete from auth.users where id = auth.uid();
    return found;
end;
$$;
revoke all on function public.chhuti_delete_account() from public, anon;
grant execute on function public.chhuti_delete_account() to authenticated;
