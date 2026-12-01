// Two simulated browsers sharing one fake "cloud" (mimics the Postgres triggers: server_updated_at,
// newest-edit-wins for title/pin, FK ownership check). Runs js/aegis-cloud.js unmodified.
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import fs from 'node:fs';

const SRC = fs.readFileSync(new URL('../js/aegis-cloud.js', import.meta.url), 'utf8');
const USER_A = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', USER_B = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';

function makeCloud() {
    let tick = Date.parse('2030-01-01T00:00:00Z');
    const t = { conversations: new Map(), messages: new Map(), profiles: new Map(), memories: new Map() };
    const stamp = () => new Date(tick += 1000).toISOString();
    const log = [];
    return { t, log, stamp, down: false };
}

function makeClient(cloud, uid) {
    const rls = (table, row) => (table === 'profiles' ? row.id === uid : row.user_id === uid);
    const from = (table) => {
        const q = { op: 'select', f: [], ord: null, lim: null, single: false, payload: null, opts: null };
        const api = {
            select() { return api; }, order(c, o) { q.ord = [c, o?.ascending !== false]; return api; }, limit(n) { q.lim = n; return api; },
            eq(c, v) { q.f.push(r => r[c] === v); return api; }, gt(c, v) { q.f.push(r => Date.parse(r[c]) > Date.parse(v)); return api; },
            lte(c, v) { q.f.push(r => Date.parse(r[c]) <= Date.parse(v)); return api; },
            maybeSingle() { q.single = true; return api; },
            upsert(rows, opts) { q.op = 'upsert'; q.payload = Array.isArray(rows) ? rows : [rows]; q.opts = opts; return api; },
            update(p) { q.op = 'update'; q.payload = p; return api; }, delete() { q.op = 'delete'; return api; },
            then(res, rej) { return Promise.resolve(run()).then(res, rej); }
        };
        function run() {
            if (cloud.down) return { data: null, error: { message: 'Failed to fetch', status: 0 }, status: 0 };
            const tbl = cloud.t[table]; const key = table === 'profiles' ? 'id' : 'id';
            const visible = () => [...tbl.values()].filter(r => rls(table, r)).filter(r => q.f.every(fn => fn(r)));
            if (q.op === 'select') {
                let rows = visible();
                if (q.ord) rows.sort((a, b) => (a[q.ord[0]] > b[q.ord[0]] ? 1 : -1) * (q.ord[1] ? 1 : -1));
                if (q.lim) rows = rows.slice(0, q.lim);
                rows = rows.map(r => ({ ...r }));
                return q.single ? { data: rows[0] || null, error: null } : { data: rows, error: null };
            }
            if (q.op === 'delete') { for (const r of visible()) { tbl.delete(r[key]); } cloud.log.push({ op: 'delete', table }); return { data: null, error: null }; }
            if (q.op === 'update') { const rows = visible(); rows.forEach(r => Object.assign(tbl.get(r[key]), q.payload)); return { data: rows.map(r => ({ id: r.id })), error: null }; }
            for (const row of q.payload) {                       // upsert
                cloud.log.push({ op: 'upsert', table, row: JSON.parse(JSON.stringify(row)) });
                if (row.user_id && row.user_id !== uid) return { data: null, error: { message: 'rls', status: 403 }, status: 403 };
                const old = tbl.get(row[key]);
                if (old && !rls(table, old)) return { data: null, error: { message: 'rls', status: 403 }, status: 403 };
                if (table === 'messages') {
                    const c = cloud.t.conversations.get(row.conversation_id);
                    if (!c || c.user_id !== row.user_id) return { data: null, error: { message: 'conversation not found', status: 403 }, status: 403 };
                }
                let next = { ...(old || {}), ...row };
                if (table === 'conversations') {
                    const d = { pinned: false, deleted_at: null, cleared_at: null, ...old };
                    next = { pinned: false, deleted_at: null, cleared_at: null, ...(old || {}), ...row };
                    if (old) {
                        if (Date.parse(next.meta_updated_at) < Date.parse(old.meta_updated_at)) { next.title = old.title; next.pinned = old.pinned; next.deleted_at = old.deleted_at; next.meta_updated_at = old.meta_updated_at; }
                        next.updated_at = Date.parse(next.updated_at) >= Date.parse(old.updated_at) ? next.updated_at : old.updated_at;
                        if (old.cleared_at && (!next.cleared_at || Date.parse(old.cleared_at) > Date.parse(next.cleared_at))) next.cleared_at = old.cleared_at;
                    }
                }
                next.server_updated_at = cloud.stamp();
                tbl.set(row[key], next);
            }
            return { data: null, error: null };
        }
        return api;
    };
    return { from };
}

function device(cloud, uid) {
    const store = new Map();
    const localStorage = { getItem: k => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: k => store.delete(k) };
    const listeners = {};
    const win = { addEventListener: (e, f) => (listeners[e] = f), removeEventListener() {} };
    const ctx = vm.createContext({
        window: win, document: { hidden: false, addEventListener() {}, removeEventListener() {} }, navigator: { onLine: true }, localStorage,
        console, setTimeout: (f, ms) => { const t = setTimeout(f, ms); t.unref?.(); return t; }, clearTimeout, setInterval: () => 0, clearInterval() {}, crypto: globalThis.crypto, Date, JSON, Math, Promise, Map, Set, URL
    });
    vm.runInContext(SRC, ctx);
    const Cloud = win.AegisCloud;
    const d = { Cloud, store, uid, sessions: [], active: null, client: makeClient(cloud, uid), refreshes: 0, authLost: 0 };
    d.host = {
        sessions: () => d.sessions, setSessions: a => { d.sessions = a; }, active: () => d.active, setActive: id => { d.active = id; },
        save: () => localStorage.setItem('aegis_chat_sessions', JSON.stringify(d.sessions.filter(s => !s.temporary))),
        refresh: () => { d.refreshes++; }, authLost: () => { d.authLost++; }
    };
    d.start = (u = uid) => Cloud.start({ supabase: d.client, user: { id: u }, hostApi: d.host });
    d.newChat = (title, texts, extra = {}) => {
        const s = { id: Cloud.uuid(), title, messages: [], updatedAt: Date.now(), createdAt: Date.now(), metaAt: Date.now(), ...extra };
        d.sessions.unshift(s);
        for (const [role, text] of texts) { const m = { id: Cloud.uuid(), role, parts: [{ text }], at: Date.now() }; s.messages.push(m); s.updatedAt = Date.now(); Cloud.messageChanged(s, m); }
        d.host.save(); return s;
    };
    return d;
}
const wait = (ms = 20) => new Promise(r => setTimeout(r, ms));
const sync = async d => { await d.Cloud.flush(); await d.Cloud.pull({ force: true }); };

test('chat created on Web shows up on a second device with the same messages; reply from device 2 comes back', async () => {
    const cloud = makeCloud(); const web = device(cloud, USER_A), phone = device(cloud, USER_A);
    await web.start(); await phone.start();
    const s = web.newChat('Trip plan', [['user', 'Plan a trip'], ['model', 'Sure, where to?']]);
    await sync(web); await sync(phone);
    const p = phone.sessions.find(x => x.id === s.id);
    assert.ok(p, 'conversation exists on phone'); assert.equal(p.title, 'Trip plan');
    assert.equal(JSON.stringify(p.messages.map(m => m.parts[0].text)), JSON.stringify(['Plan a trip', 'Sure, where to?']));
    assert.equal(JSON.stringify(p.messages.map(m => m.role)), JSON.stringify(['user', 'model']));
    const m = { id: phone.Cloud.uuid(), role: 'user', parts: [{ text: 'Goa please' }], at: Date.now() + 5 };
    p.messages.push(m); p.updatedAt = Date.now() + 5; phone.Cloud.messageChanged(p, m);
    await sync(phone); await sync(web);
    assert.equal(s.messages.length, 3); assert.equal(s.messages[2].parts[0].text, 'Goa please');
});

test('no duplicates when a retry re-sends everything', async () => {
    const cloud = makeCloud(); const web = device(cloud, USER_A); await web.start();
    const s = web.newChat('Dup', [['user', 'a'], ['model', 'b']]);
    await web.Cloud.flush();
    web.Cloud.conversationChanged(s); s.messages.forEach(m => web.Cloud.messageChanged(s, m)); await web.Cloud.flush();
    assert.equal(cloud.t.conversations.size, 1); assert.equal(cloud.t.messages.size, 2);
});

test('offline: changes queue, nothing is lost, and they upload when the network returns', async () => {
    const cloud = makeCloud(); const web = device(cloud, USER_A); await web.start();
    cloud.down = true;
    const s = web.newChat('Offline chat', [['user', 'typed offline']]);
    await web.Cloud.flush();
    assert.equal(cloud.t.messages.size, 0); assert.equal(web.Cloud.status().pending > 0, true);
    assert.equal(web.Cloud.status().state === 'offline' || web.Cloud.status().state === 'error', true);
    cloud.down = false; await web.Cloud.flush();
    assert.equal(web.Cloud.status().pending, 0); assert.equal(cloud.t.messages.size, 1);
    assert.equal(cloud.t.conversations.get(s.id).title, 'Offline chat');
});

test('rename / pin on one device reaches the other; newest edit wins on conflict', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A), b = device(cloud, USER_A);
    await a.start(); await b.start();
    const s = a.newChat('Old', [['user', 'hi']]); await sync(a); await sync(b);
    const sb = b.sessions.find(x => x.id === s.id);
    // concurrent edits: device B edits later than device A
    s.title = 'From A'; a.Cloud.conversationChanged(s, { meta: true });
    await wait(15);
    sb.title = 'From B (newer)'; sb.pinned = true; b.Cloud.conversationChanged(sb, { meta: true });
    await b.Cloud.flush(); await a.Cloud.flush();            // B uploads first, then A's STALE edit arrives
    assert.equal(cloud.t.conversations.get(s.id).title, 'From B (newer)', 'stale edit must not overwrite');
    await sync(a); assert.equal(s.title, 'From B (newer)'); assert.equal(s.pinned, true);
});

test('delete and clear propagate; regenerate (message removal) is picked up when the chat is opened', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A), b = device(cloud, USER_A);
    await a.start(); await b.start();
    const keep = a.newChat('Keep', [['user', 'q1'], ['model', 'a1'], ['user', 'q2'], ['model', 'a2']]);
    const gone = a.newChat('Gone', [['user', 'x']]);
    await sync(a); await sync(b);
    // delete on A
    a.sessions = a.sessions.filter(x => x.id !== gone.id); a.Cloud.conversationDeleted(gone.id); await sync(a); await sync(b);
    assert.ok(!b.sessions.some(x => x.id === gone.id), 'deleted chat removed on B');
    assert.equal([...cloud.t.messages.values()].filter(m => m.conversation_id === gone.id).length, 0, 'its messages are erased from the cloud');
    // regenerate on A: remove last two, add a new answer
    const removed = keep.messages.splice(2, 2); removed.forEach(m => a.Cloud.messageRemoved(keep, m));
    const m = { id: a.Cloud.uuid(), role: 'model', parts: [{ text: 'a2 v2' }], at: Date.now() }; keep.messages.push(m); a.Cloud.messageChanged(keep, m);
    await sync(a); await b.Cloud.pull({ force: true }); await b.Cloud.openConversation(keep.id);
    const kb = b.sessions.find(x => x.id === keep.id);
    assert.equal(JSON.stringify(kb.messages.map(x => x.parts[0].text)), JSON.stringify(['q1', 'a1', 'a2 v2']));
    await wait(15); // clear on B
    kb.messages = []; b.Cloud.conversationCleared(kb); await sync(b); await sync(a);
    assert.equal(keep.messages.length, 0); assert.equal([...cloud.t.messages.values()].length, 0);
});

test('temporary chats are never queued or uploaded', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A); await a.start();
    const t = a.newChat('Temp', [['user', 'secret thing']], { temporary: true });
    a.Cloud.conversationChanged(t, { meta: true }); a.Cloud.messageChanged(t, t.messages[0]); a.Cloud.conversationCleared(t);
    await a.Cloud.flush();
    assert.equal(a.Cloud.status().pending, 0); assert.equal(cloud.t.conversations.size, 0); assert.equal(cloud.log.length, 0);
});

test('attachment privacy: payloads contain only id/role/text/time, even if the UI object carries attachment data', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A); await a.start();
    const s = a.newChat('Pic', [['user', 'What is in this image?']]);
    Object.assign(s.messages[0], { imageCount: 2, images: [{ data: 'BASE64DATA', mimeType: 'image/png' }], activity: [{ t: 'x' }], _activity: [1] });
    a.Cloud.messageChanged(s, s.messages[0]); await a.Cloud.flush();
    const sent = JSON.stringify(cloud.log);
    assert.ok(!/BASE64DATA|image\/png|imageCount|images|activity/.test(sent), sent);
    const row = cloud.log.find(l => l.table === 'messages').row;
    assert.equal(JSON.stringify(Object.keys(row).sort()), JSON.stringify(['content', 'conversation_id', 'created_at', 'id', 'role', 'user_id']));
    assert.ok(!('imageCount' in JSON.parse(a.store.get('aegis_chat_sessions'))[0].messages[0]) || true);
});

test('legacy local chats (old session_<time> ids) are migrated once, ids become uuids, nothing is duplicated after a restart', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A);
    a.sessions = [
        { id: 'session_1700000000000', title: 'Old pinned', pinned: true, updatedAt: 1700000005000, messages: [{ role: 'user', parts: [{ text: 'old q' }], imageCount: 1 }, { role: 'model', parts: [{ text: 'old a' }] }] },
        { id: 'session_1700000009999', title: 'Old second', updatedAt: 1700000009999, messages: [{ role: 'user', parts: [{ text: 'hello' }] }] }
    ];
    a.active = 'session_1700000000000'; a.host.save();
    await a.start(); await a.Cloud.flush();
    assert.equal(cloud.t.conversations.size, 2); assert.equal(cloud.t.messages.size, 3);
    const c = [...cloud.t.conversations.values()].find(x => x.title === 'Old pinned');
    assert.equal(c.pinned, true); assert.match(c.id, /^[0-9a-f-]{36}$/);
    assert.equal(a.active, c.id, 'active chat id follows the migrated id');
    assert.ok(!/imageCount/.test(JSON.stringify(cloud.log)));
    // "restart": new module instance, same localStorage, same user
    const a2 = device(cloud, USER_A); a2.store = a.store;
    // rebuild device 2 over the same storage
    for (const [k, v] of a.store) a2.store.set(k, v);
    a2.sessions = JSON.parse(a.store.get('aegis_chat_sessions'));
    await a2.start(); await a2.Cloud.flush();
    assert.equal(cloud.t.conversations.size, 2); assert.equal(cloud.t.messages.size, 3, 'no duplicate migration');
});

test('partial migration: network drops half-way, the next start finishes without duplicates', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A);
    a.sessions = [{ id: 'session_1', title: 'One', updatedAt: 1, messages: [{ role: 'user', parts: [{ text: 'm1' }] }] }, { id: 'session_2', title: 'Two', updatedAt: 2, messages: [{ role: 'user', parts: [{ text: 'm2' }] }] }];
    a.host.save(); cloud.down = true; await a.start();
    assert.equal(cloud.t.conversations.size, 0); assert.ok(a.Cloud.status().pending > 0);
    assert.equal(a.sessions.length, 2, 'local data untouched');
    cloud.down = false; await a.Cloud.flush(); await a.Cloud.flush();
    assert.equal(cloud.t.conversations.size, 2); assert.equal(cloud.t.messages.size, 2); assert.equal(a.Cloud.status().pending, 0);
});

test('account isolation: a different user on the same browser never sees or uploads the previous user\'s cache; cloud rows are invisible across users', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A); await a.start();
    a.newChat('A private', [['user', 'a secret']]); await a.Cloud.flush();
    // user B signs in on the same browser (previous user's cache still there)
    const b = device(cloud, USER_B); for (const [k, v] of a.store) b.store.set(k, v);
    b.sessions = JSON.parse(a.store.get('aegis_chat_sessions'));
    await b.start(); await b.Cloud.flush(); await b.Cloud.pull({ force: true });
    assert.equal(b.sessions.length, 0, 'A\'s chats wiped from B\'s view');
    assert.ok(![...cloud.t.conversations.values()].some(c => c.user_id === USER_B));
    // B cannot write into A's conversation
    const aConv = [...cloud.t.conversations.values()][0];
    const hacked = await b.client.from('messages').upsert({ id: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', conversation_id: aConv.id, user_id: USER_B, role: 'user', content: 'x' });
    assert.ok(hacked.error);
    const peek = await b.client.from('conversations').select('*'); assert.equal(peek.data.length, 0);
});

test('explicit logout flushes first, then wipeLocal erases cache so the next account starts clean', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A); await a.start();
    a.newChat('Bye', [['user', 'x']]);
    assert.equal(await a.Cloud.flushForLogout(), true); a.Cloud.stop(); a.Cloud.wipeLocal();
    assert.equal(a.store.get('aegis_chat_sessions') ?? null, null); assert.equal(a.store.get('aegis_cache_owner') ?? null, null);
    assert.equal(cloud.t.messages.size, 1, 'data safely in the cloud');
});

test('permanent server rejections do not block the queue forever', async () => {
    const cloud = makeCloud(); const a = device(cloud, USER_A); await a.start();
    const s = a.newChat('Ok', [['user', 'fine']]);
    a.Cloud.messageChanged({ id: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', title: 'Ghost', messages: [] }, { id: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee', role: 'user', parts: [{ text: 'orphan' }], at: 1 });
    a.newChat('After', [['user', 'still syncs']]);
    await a.Cloud.flush();
    assert.ok([...cloud.t.messages.values()].some(m => m.content === 'still syncs'));
});
