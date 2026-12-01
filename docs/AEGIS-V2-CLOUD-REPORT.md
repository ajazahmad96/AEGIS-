# AEGIS V2 — Cloud accounts, sync & memory: verification report

Written honestly: every claim below says whether it was **actually run**, and where.

## 1. What was and was not verified

| Area | Status | How |
|---|---|---|
| Server auth (401 missing/invalid, 401 `session_expired`, 403 unverified, user id from token only) | **Verified** (mocked Supabase) | `tests/server.test.mjs` |
| CORS (foreign origin blocked, own origin + `ALLOWED_ORIGINS` allowed, preflight, native has no Origin) | **Verified** (mocked) | same |
| Memory retrieval (only relevant items, user JWT + publishable key, never `service_role`, off ⇒ none) | **Verified** (mocked) | same |
| Memory extraction (sensitive/duplicate/not-about-user filtered, owner = verified id, off ⇒ nothing, trivial text ⇒ nothing) | **Verified** (mocked model) | same |
| Web sync engine: create/sync across 2 devices, reply from device 2, no duplicates on retry, offline queue + recovery, rename/pin conflict (newest wins), delete, clear, regenerate, temp chats never uploaded, attachment fields never uploaded, legacy migration (+ restart, + partial failure), account isolation, logout flush + wipe, poison-op handling | **Verified** against a fake cloud that mimics the SQL triggers | `tests/web-cloud.test.mjs` (12 tests) |
| `index.html` / `js/*.js` syntax | **Verified** (`node --check`) | — |
| **Real browser behaviour** (UI layout, dark mode, responsive, auth screens, memory UI, Customize/Profile pages) | **NOT tested** — no browser in this environment | needs manual run |
| **Supabase Auth flows** (sign-up, e-mail verification link, login, password reset, Google OAuth, session persistence after browser restart) | **NOT tested** — no network access to Supabase; code written against documented Supabase Auth/PostgREST behaviour | needs manual run |
| **Actual database schema** | **NOT inspected** — I have no access to your project. The migration is defensive, but column names in your existing tables may differ (see §5) | run `00_inspect_schema.sql` first |
| **RLS two-account isolation on the real DB** | **NOT run** — script provided (`02_verify_rls.sql`); mocked isolation only | run it |
| **Android build** | **NOT built** — no Android SDK / Kotlin / Gradle and no network here. Kotlin was reviewed by hand only; expect to fix a few compile errors on the first build | run the GitHub workflow / Android Studio |
| **Android runtime** (login, session restore after reboot, deep links, Room 2→3 migration on a real DB, sync, memory UI, offline) | **NOT tested** | needs device |
| Cross-platform scenario (Web ↔ Android), cross-logout independence | **NOT tested end-to-end.** Independence is by design (`scope:'local'` / `scope=local`); sync logic is covered by the two-device simulation | needs manual run |

**No APK was built. No OAuth flow was run. No browser test was run.**

## 2. Security implementation summary

- **JWT verification** (`core/supabase/client.js`): bearer token checked with Supabase Auth `GET /auth/v1/user` (signature, expiry *and* revocation), 30 s positive cache. Unverified e-mail ⇒ 403. User id is derived **only** from this result; any `userId` in the body is ignored (tested).
- **RLS preserved**: every database call from the server uses the caller's own access token + the publishable key. `service_role` is not used or referenced. Clients (web supabase-js, Android REST) also act as the user.
- **DB guard triggers** (migration): ownership immutable; messages may only be added to the same user's conversation; stale title/pin edits cannot overwrite newer ones; `server_updated_at` set by the server.
- **CORS**: no wildcard. Allowed: the deployment's own host, `VERCEL_PROJECT_PRODUCTION_URL`, `ALLOWED_ORIGINS`, localhost outside production. No credentials header (bearer auth). Android sends no Origin and is unaffected.
- **Secrets**: none in source/README/ZIP (scan in §6). The publishable key is public by design; `/api/config` serves only URL + publishable key.
- **Android**: session in `EncryptedSharedPreferences` (Keystore, AES-256); unreadable store ⇒ reset, never plain text; `allowBackup=false` (already set) so tokens are not backed up; PKCE for Google / confirmation / reset; passwords never stored; offline refresh failure never logs out.
- **Web**: supabase-js PKCE flow, session in its own localStorage key; passwords never stored; logout uses `scope:'local'`.
- **Privacy**: payload builders contain no attachment/file field at all (tested); web strips `imageCount`/`images`/`_*` before persisting; thinking steps are never synced and not persisted when an image was involved; Android migration zeroes `imageCount`.
- **Prompt-injection hygiene**: memories are injected labelled as background data, not instructions.

## 3. Design notes that affect behaviour

- Memory extraction is a **second, client-triggered call** (`POST /api/memory`) after the reply, so chat latency is unchanged and Vercel freezing the function after the response cannot cut it off. Clients never call it for temporary chats or exchanges with images (the server cannot know a chat is temporary — that rule lives in the clients).
- Deleting a conversation writes a **tombstone** (`deleted_at`) and erases its messages, so other devices learn about the deletion.
- Message removal (regenerate) on one device is picked up on another when that conversation is **opened** (reconcile on open), not by the background poll.
- Sync pulls on start, on foreground/visibility, on network return and every 60 s while visible/foreground. No realtime subscription.

## 4. Files

**Added**
`api/config.js`, `api/memory.js`, `core/cors.js`, `core/memory.js`, `core/supabase/client.js`, `js/aegis-auth.js`, `js/aegis-cloud.js`, `supabase/00_inspect_schema.sql`, `supabase/01_aegis_cloud_sync.sql`, `supabase/02_verify_rls.sql`, `tests/server.test.mjs`, `tests/web-cloud.test.mjs`, `docs/AEGIS-V2-CLOUD-REPORT.md`,
Android: `data/auth/{AuthModels,AuthRepository,AuthHttp,Pkce,SessionStore}.kt`, `data/cloud/{SupabaseRest,SyncEngine,MemoryRepository}.kt`, `ui/auth/{AuthScreen,AuthViewModel}.kt`, `ui/settings/AccountMemorySections.kt`.

**Modified**
`api/chat.js` (auth, CORS, memory context — AI pipeline untouched), `index.html` (auth overlay, Account card in Profile, Memory in Customize AEGIS, sync hooks, no-attachment persistence), `package.json` (test script), `.vercelignore`, `README.md`, `.github/workflows/android-build.yml`,
Android: `app/build.gradle.kts`, `gradle.properties`, `AndroidManifest.xml`, `AegisApp.kt`, `MainActivity.kt`, `data/ChatRepository.kt`, `data/local/{AppDatabase,ChatDao,Entities}.kt`, `data/prefs/SettingsStore.kt`, `data/remote/{AegisApi,ApiModels}.kt`, `util/ServerUrl.kt`, `ui/AppViewModelProvider.kt`, `ui/chat/ChatViewModel.kt`, `ui/settings/{SettingsScreen,SettingsViewModel}.kt`.

Confirmed: `core/inpuut.js` and `core/pipeeeline.js` are imported nowhere (searched all JS/HTML/Kotlin); left untouched.

## 5. Remaining manual steps / things to check first

1. Run `00_inspect_schema.sql`; confirm: `messages.role` has no CHECK that rejects `'model'`; no extra NOT NULL columns without defaults on `conversations/messages/memories/profiles`; `handle_new_user()` still creates the profile row. Then run `01_aegis_cloud_sync.sql`.
2. Supabase → Authentication → URL Configuration: add the web origin(s) and `aegis://auth/callback` to Redirect URLs.
3. Add `SUPABASE_PUBLISHABLE_KEY` as a GitHub secret (or Gradle property) for the Android build.
4. Pin check: the web page loads `@supabase/supabase-js@2.45.4` from jsDelivr (exact version, chosen from memory — confirm it exists/upgrade to a current release ≥ 2 weeks old).
5. Build Android; fix any compile errors; test on a device (list in §1).
6. Run `02_verify_rls.sql` with two test users.

## 6. Known limitations

- Android could not be compiled or run here (see §1).
- Client clocks decide title/pin conflicts (`metaAt`); a badly skewed device clock could lose such a race. Message/activity discovery uses server time.
- The web "Image attached" tag and Android's tag disappear after a reload/restart (by design: no attachment metadata is stored). Regenerating an image message after a restart is not blocked, and would resend without the image.
- "Show thinking" steps are device-local and do not sync.
- Search covers the locally cached history (everything is pulled to the device, so this includes other devices' chats).
- Voice (audio) requests cannot use memory retrieval for that turn (the transcript is only known after the request).
- Memory extraction quality depends on the fast model; the sensitive-pattern filter is conservative regex, not a guarantee.
- Legacy local chats are claimed by the first account that signs in on that device (there is no prompt).
- Android refresh after long offline periods needs the refresh token to still be valid server-side (Supabase default: indefinite unless revoked or the session timebox/inactivity limits are configured).
- Deep-link scheme `aegis://` could be claimed by another app; PKCE prevents code theft. Android App Links (https) would be stronger.
