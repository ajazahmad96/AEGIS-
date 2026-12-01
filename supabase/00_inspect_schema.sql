-- =====================================================================
-- AEGIS · STEP 0 — READ-ONLY schema inspection.
-- Run in Supabase → SQL Editor BEFORE the migration. It changes nothing.
-- Compare the output with the columns the migration expects (see README).
-- =====================================================================

-- 1) Columns of the four AEGIS tables
select table_name, ordinal_position as pos, column_name, data_type, is_nullable, column_default
from information_schema.columns
where table_schema = 'public' and table_name in ('profiles','conversations','messages','memories')
order by table_name, ordinal_position;

-- 2) Constraints (look for CHECK constraints on messages.role!)
select conrelid::regclass as table_name, conname, contype, pg_get_constraintdef(oid) as definition
from pg_constraint
where connamespace = 'public'::regnamespace
  and conrelid::regclass::text in ('profiles','conversations','messages','memories')
order by 1, 2;

-- 3) RLS status and policies
select c.relname as table_name, c.relrowsecurity as rls_enabled
from pg_class c where c.relnamespace = 'public'::regnamespace and c.relname in ('profiles','conversations','messages','memories');

select tablename, policyname, cmd, roles, qual, with_check
from pg_policies where schemaname = 'public' and tablename in ('profiles','conversations','messages','memories')
order by tablename, cmd;

-- 4) Triggers and the profile-creation function
select event_object_table as table_name, trigger_name, action_timing, event_manipulation
from information_schema.triggers where trigger_schema in ('public','auth') order by 1, 2;

select pg_get_functiondef('public.handle_new_user()'::regprocedure);

-- 5) Row counts (existing data that must be preserved)
select 'profiles' t, count(*) from public.profiles union all
select 'conversations', count(*) from public.conversations union all
select 'messages', count(*) from public.messages union all
select 'memories', count(*) from public.memories;
