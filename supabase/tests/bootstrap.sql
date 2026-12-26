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
-- Just enough of Supabase Storage for the bucket and policy migrations. Like the real one, it refuses to delete with SQL.
create schema storage;
create table storage.buckets(id text primary key, name text not null unique, public boolean default false, file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects(id uuid primary key default gen_random_uuid(), bucket_id text references storage.buckets(id), name text, owner_id text,
    created_at timestamptz default now(), unique (bucket_id, name));
alter table storage.objects enable row level security;
create function storage.protect_delete() returns trigger language plpgsql as $$
begin raise exception using errcode = '42501', message = 'Direct deletion from storage tables is not allowed. Use the Storage API instead.'; end $$;
create trigger protect_objects_delete before delete on storage.objects for each statement execute function storage.protect_delete();
grant usage on schema storage to anon, authenticated, service_role;
grant all on storage.objects, storage.buckets to anon, authenticated, service_role;
