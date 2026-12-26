-- For an empty, disposable PostgreSQL database only. Never apply on Supabase.
create schema auth;
create role anon;
create role authenticated;
create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql stable as $$
    select current_setting('request.jwt.claim.sub', true)::uuid
$$;
grant usage on schema auth to authenticated;
do $$ begin
    if to_regrole('service_role') is null then create role service_role bypassrls; end if;
end $$;
-- Supabase Vault keeps secrets encrypted. Here only its view matters.
create schema vault;
create table vault.decrypted_secrets(name text, decrypted_secret text);
