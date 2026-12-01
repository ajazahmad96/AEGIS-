-- =====================================================================
-- AEGIS · STEP 2 — manual RLS isolation check (run in the SQL editor).
-- Replace the two UUIDs with the ids of two TEST users (Authentication → Users).
-- Everything is rolled back at the end; it leaves no data behind.
-- Expected: every "must be 0" query returns 0 and the last INSERT raises an error.
-- =====================================================================
begin;
  -- as user A: create a conversation and a memory
  set local role authenticated;
  select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-00000000000A","role":"authenticated"}', true);
  insert into public.conversations (id, user_id, title) values ('aaaaaaaa-0000-4000-8000-000000000001', '00000000-0000-0000-0000-00000000000A', 'A private chat');
  insert into public.memories (user_id, content) values ('00000000-0000-0000-0000-00000000000A', 'User likes isolation tests');

  -- as user B: must see / change nothing of A
  select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-00000000000B","role":"authenticated"}', true);
  select count(*) as must_be_0_conversations from public.conversations;
  select count(*) as must_be_0_memories from public.memories;
  update public.conversations set title = 'hacked' where id = 'aaaaaaaa-0000-4000-8000-000000000001';   -- 0 rows
  delete from public.memories;                                                                            -- 0 rows
  insert into public.messages (conversation_id, user_id, role, content)
    values ('aaaaaaaa-0000-4000-8000-000000000001', '00000000-0000-0000-0000-00000000000B', 'user', 'x'); -- must ERROR
rollback;
