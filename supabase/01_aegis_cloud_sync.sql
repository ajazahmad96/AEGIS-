-- =====================================================================
-- AEGIS · STEP 1 — backward-compatible migration (idempotent).
-- Safe to run more than once. It never drops tables, columns, policies,
-- data or existing functions. Run 00_inspect_schema.sql first and read
-- README → "Database" if your existing column names differ.
--
-- Columns AEGIS uses
--   conversations: id uuid, user_id uuid, title, pinned, created_at, updated_at,
--                  meta_updated_at, deleted_at, cleared_at, server_updated_at
--   messages:      id uuid, conversation_id uuid, user_id uuid, role ('user'|'model'),
--                  content text, created_at, server_updated_at
--   memories:      id uuid, user_id uuid, content, category, source, created_at, updated_at
--   profiles:      id uuid (= auth.users.id), display_name, profession, about, memory_enabled
-- No attachment/file/image column exists or is added, on purpose.
-- =====================================================================

create extension if not exists pgcrypto;

-- ---------- tables (only created if missing) -------------------------
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade
);
create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade
);
create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade
);
create table if not exists public.memories (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade
);

-- ---------- columns (only added if missing) --------------------------
alter table public.profiles add column if not exists display_name text;
alter table public.profiles add column if not exists profession text;
alter table public.profiles add column if not exists about text;
alter table public.profiles add column if not exists memory_enabled boolean not null default true;

alter table public.conversations add column if not exists title text not null default 'New conversation';
alter table public.conversations add column if not exists pinned boolean not null default false;
alter table public.conversations add column if not exists created_at timestamptz not null default now();
alter table public.conversations add column if not exists updated_at timestamptz not null default now();
alter table public.conversations add column if not exists meta_updated_at timestamptz not null default now();
alter table public.conversations add column if not exists deleted_at timestamptz;
alter table public.conversations add column if not exists cleared_at timestamptz;
alter table public.conversations add column if not exists server_updated_at timestamptz not null default now();

alter table public.messages add column if not exists role text not null default 'user';
alter table public.messages add column if not exists content text not null default '';
alter table public.messages add column if not exists created_at timestamptz not null default now();
alter table public.messages add column if not exists server_updated_at timestamptz not null default now();

alter table public.memories add column if not exists content text not null default '';
alter table public.memories add column if not exists category text not null default 'fact';
alter table public.memories add column if not exists source text not null default 'auto';
alter table public.memories add column if not exists created_at timestamptz not null default now();
alter table public.memories add column if not exists updated_at timestamptz not null default now();

-- the owner defaults to the caller; RLS still rejects any other value
alter table public.conversations alter column user_id set default auth.uid();
alter table public.messages      alter column user_id set default auth.uid();
alter table public.memories      alter column user_id set default auth.uid();

-- ---------- indexes ----------------------------------------------------
create index if not exists conversations_user_updated_idx on public.conversations (user_id, updated_at desc);
create index if not exists conversations_user_server_idx  on public.conversations (user_id, server_updated_at);
create index if not exists messages_conv_created_idx      on public.messages (conversation_id, created_at);
create index if not exists messages_user_server_idx       on public.messages (user_id, server_updated_at);
create index if not exists memories_user_updated_idx      on public.memories (user_id, updated_at desc);

-- server-side change stamp: lets every device ask "what changed since I last looked?"
-- (client clocks are never used for this, so offline edits uploaded later are still found)
create or replace function public.aegis_touch_server_ts() returns trigger
language plpgsql as $$
begin
  new.server_updated_at := clock_timestamp();
  return new;
end $$;

drop trigger if exists aegis_zz_touch_conversations on public.conversations;
create trigger aegis_zz_touch_conversations before insert or update on public.conversations
  for each row execute function public.aegis_touch_server_ts();
drop trigger if exists aegis_zz_touch_messages on public.messages;
create trigger aegis_zz_touch_messages before insert or update on public.messages
  for each row execute function public.aegis_touch_server_ts();

-- one memory per user per distinct text (skipped, with a notice, if old duplicates exist)
do $$ begin
  create unique index if not exists memories_user_content_uq
    on public.memories (user_id, md5(lower(btrim(content))));
exception when others then
  raise notice 'memories_user_content_uq skipped: %', sqlerrm;
end $$;

-- ---------- conflict resolution (never let stale data win) -------------
create or replace function public.aegis_conversation_merge() returns trigger
language plpgsql as $$
begin
  -- title / pinned / deleted_at travel together with meta_updated_at: the newest edit wins
  if new.meta_updated_at < old.meta_updated_at then
    new.title := old.title;
    new.pinned := old.pinned;
    new.deleted_at := old.deleted_at;
    new.meta_updated_at := old.meta_updated_at;
  end if;
  new.updated_at := greatest(new.updated_at, old.updated_at);   -- last activity only moves forward
  new.cleared_at := greatest(new.cleared_at, old.cleared_at);   -- GREATEST ignores NULL
  new.user_id := old.user_id;                                    -- ownership never changes
  new.created_at := old.created_at;
  return new;
end $$;

drop trigger if exists aegis_conversation_merge on public.conversations;
create trigger aegis_conversation_merge before update on public.conversations
  for each row execute function public.aegis_conversation_merge();

-- a message may only be added to a conversation the same user owns (RLS hides other users' rows)
create or replace function public.aegis_message_guard() returns trigger
language plpgsql as $$
begin
  if tg_op = 'INSERT' then
    if not exists (select 1 from public.conversations c where c.id = new.conversation_id and c.user_id = new.user_id) then
      raise exception 'conversation not found for this user' using errcode = '42501';
    end if;
  else
    new.user_id := old.user_id;
    new.conversation_id := old.conversation_id;
    new.created_at := old.created_at;
  end if;
  return new;
end $$;

drop trigger if exists aegis_message_guard on public.messages;
create trigger aegis_message_guard before insert or update on public.messages
  for each row execute function public.aegis_message_guard();

create or replace function public.aegis_memory_guard() returns trigger
language plpgsql as $$
begin
  new.user_id := old.user_id;
  new.created_at := old.created_at;
  return new;
end $$;

drop trigger if exists aegis_memory_guard on public.memories;
create trigger aegis_memory_guard before update on public.memories
  for each row execute function public.aegis_memory_guard();

-- ---------- RLS ---------------------------------------------------------
alter table public.profiles      enable row level security;
alter table public.conversations enable row level security;
alter table public.messages      enable row level security;
alter table public.memories      enable row level security;

grant select, insert, update, delete on public.profiles, public.conversations, public.messages, public.memories to authenticated;

-- Policies are created ONLY for a table that has none yet. Existing policies are never touched.
do $$
declare t text;
begin
  foreach t in array array['conversations','messages','memories'] loop
    if not exists (select 1 from pg_policies where schemaname='public' and tablename=t) then
      execute format('create policy "%1$s_own_select" on public.%1$s for select to authenticated using (user_id = (select auth.uid()))', t);
      execute format('create policy "%1$s_own_insert" on public.%1$s for insert to authenticated with check (user_id = (select auth.uid()))', t);
      execute format('create policy "%1$s_own_update" on public.%1$s for update to authenticated using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()))', t);
      execute format('create policy "%1$s_own_delete" on public.%1$s for delete to authenticated using (user_id = (select auth.uid()))', t);
    end if;
  end loop;
  if not exists (select 1 from pg_policies where schemaname='public' and tablename='profiles') then
    create policy "profiles_own_select" on public.profiles for select to authenticated using (id = (select auth.uid()));
    create policy "profiles_own_insert" on public.profiles for insert to authenticated with check (id = (select auth.uid()));
    create policy "profiles_own_update" on public.profiles for update to authenticated using (id = (select auth.uid())) with check (id = (select auth.uid()));
  end if;
end $$;
