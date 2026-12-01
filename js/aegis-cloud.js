/* =====================================================================
   AEGIS web · cloud chat sync, cloud memory, profile sync

   Offline-first: the browser keeps a local cache (the same localStorage
   key as before) and an OUTBOX of pending changes. Every change is written
   locally first, then pushed in the background; pulls bring in what other
   devices did. Nothing here blocks the chat UI.

   Privacy (strict): only conversation titles and plain TEXT messages are
   ever sent. There is no attachment, image, file or metadata field in any
   payload built below, and temporary chats are never queued.

   Identity: the database owner is always the authenticated user; RLS in
   Postgres enforces it. user_id is only set from the verified session.
   ===================================================================== */
(() => {
'use strict';

const K = { sessions: 'aegis_chat_sessions', active: 'aegis_active_session', outbox: 'aegis_outbox_v1', cursor: 'aegis_sync_cursor_v1',
            owner: 'aegis_cache_owner', memOn: 'aegis_memory_enabled', profile: 'aegis_user_profile' };
const PAGE = 500, OVERLAP_MS = 5000, MAX_BATCH = 50, MAX_TEXT = 20000;

const ls = {
    get(k, fb = null) { try { const v = localStorage.getItem(k); return v === null ? fb : JSON.parse(v); } catch { return fb; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* storage full/unavailable */ } },
    raw(k) { try { return localStorage.getItem(k); } catch { return null; } },
    setRaw(k, v) { try { localStorage.setItem(k, v); } catch { /* ignore */ } },
    del(k) { try { localStorage.removeItem(k); } catch { /* ignore */ } }
};
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const isUuid = s => UUID_RE.test(String(s || ''));
function uuid() {
    if (globalThis.crypto?.randomUUID) return crypto.randomUUID();
    const b = crypto.getRandomValues(new Uint8Array(16)); b[6] = (b[6] & 15) | 64; b[8] = (b[8] & 63) | 128;
    const h = [...b].map(x => x.toString(16).padStart(2, '0')).join('');
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}
const iso = ms => new Date(ms || Date.now()).toISOString();
const ms = s => { const t = Date.parse(s); return Number.isFinite(t) ? t : 0; };

let client = null, userId = null, host = null, outbox = [], failed = [], flushing = false, again = false;
let legacyStart = false, retryTimer = null, retryDelay = 2000, pollTimer = null, lastPull = 0, state = 'idle', lastSync = 0, statusCb = null;
const reconciledAt = new Map();

/* ------------------------------------------------------------ status */
function setState(s) { state = s; statusCb?.(status()); }
function status() { return { state, pending: outbox.length, failed: failed.length, lastSync, online: navigator.onLine !== false }; }

/* ------------------------------------------------------------ outbox */
const keyOf = op => `${op.t}:${op.id}`;
function persistOutbox() { ls.set(K.outbox, { owner: userId, ops: outbox, failed }); }
function enqueue(op) {
    if (!userId) return;
    const k = keyOf(op);
    const i = outbox.findIndex(o => keyOf(o) === k);
    if (i >= 0) outbox[i] = { ...outbox[i], ...op }; else outbox.push(op);
    persistOutbox(); statusCb?.(status());
    scheduleFlush(250);
}
function dropWhere(fn) { const n = outbox.length; outbox = outbox.filter(o => !fn(o)); if (outbox.length !== n) persistOutbox(); }
const hasPending = (t, id) => outbox.some(o => o.t === t && o.id === id);

function scheduleFlush(delay) { clearTimeout(retryTimer); retryTimer = setTimeout(flush, delay); }

/* ------------------------------------------------------------ local model helpers */
const sessions = () => host.sessions();
const local = id => sessions().find(s => s.id === id) || null;
const textOf = m => (m?.parts?.[0]?.text || '');

/** Gives every non-temporary session / message a stable uuid + timestamps. Returns ids that were new. */
function normalize() {
    const touched = [];
    let activeFix = null;
    for (const s of sessions()) {
        if (s.temporary) continue;
        if (!isUuid(s.id)) {                         // legacy "session_<time>" id -> stable uuid, old id kept for reference
            const old = s.id; s.legacyId = old; s.id = uuid();
            if (host.active() === old) activeFix = s.id;
            touched.push(s.id);
        }
        const first = s.messages?.[0]?.at;
        s.createdAt = s.createdAt || first || s.updatedAt || Date.now();
        s.metaAt = s.metaAt || s.updatedAt || s.createdAt;
        s.updatedAt = s.updatedAt || s.createdAt;
        let t = s.createdAt;
        for (const m of s.messages || []) {
            if (!isUuid(m.id)) { m.id = uuid(); if (!touched.includes(s.id)) touched.push(s.id); }
            m.at = m.at || (t += 1);
            t = Math.max(t, m.at);
            delete m.imageCount;                      // attachment metadata is never kept in history
            delete m.images;
        }
    }
    if (activeFix) host.setActive(activeFix);
    return touched;
}

/* ------------------------------------------------------------ local change hooks (called by the UI) */
const api = {
    uuid, isUuid,

    /** Brand-new or edited conversation metadata (title, pin). */
    conversationChanged(s, { meta = false } = {}) {
        if (!s || s.temporary) return;
        if (!isUuid(s.id)) s.id = uuid();
        s.createdAt = s.createdAt || Date.now();
        if (meta || !s.metaAt) s.metaAt = Date.now();
        enqueue({ t: 'conv', id: s.id });
    },
    /** A message was added or its text changed. */
    messageChanged(s, m) {
        if (!s || s.temporary || !m) return;
        if (!isUuid(m.id)) m.id = uuid();
        m.at = m.at || Date.now();
        delete m.sy;                                  // needs (re)upload
        api.conversationChanged(s);
        enqueue({ t: 'msg', id: m.id, c: s.id });
    },
    /** A message was removed locally (regenerate / failed send). */
    messageRemoved(s, m) {
        if (!s || s.temporary || !m || !isUuid(m.id)) return;
        const hadPending = hasPending('msg', m.id);
        dropWhere(o => o.t === 'msg' && o.id === m.id);
        if (m.sy || !hadPending) enqueue({ t: 'msgdel', id: m.id });
    },
    conversationCleared(s) {
        if (!s || s.temporary) return;
        const at = Date.now(); s.clearedAt = at; s.updatedAt = at; s.metaAt = Math.max(s.metaAt || 0, at);
        dropWhere(o => o.t === 'msg' && o.c === s.id);
        enqueue({ t: 'clear', id: s.id, at });
    },
    conversationDeleted(id, { silent = false } = {}) {
        if (!isUuid(id)) return;
        dropWhere(o => o.id === id || o.c === id);
        enqueue({ t: 'convdel', id, at: Date.now() });
    },

    /* ------------------------------------------------------------ lifecycle */
    status, flush, pull,
    onStatus(fn) { statusCb = fn; fn?.(status()); },
    retryNow() { retryDelay = 2000; return flush().then(() => pull({ force: true })); },

    /** Called once a verified session exists. Prepares the cache for THIS user and starts syncing. */
    async start({ supabase, user, hostApi }) {
        client = supabase; userId = user.id; host = hostApi;
        const owner = ls.raw(K.owner);
        let legacy = false;
        if (owner && owner !== userId) {                       // cache belongs to another account: never mix
            host.setSessions([]); host.setActive(null); ls.del(K.cursor); ls.del(K.outbox); ls.del(K.profile); ls.del(K.memOn);
        } else if (!owner) legacy = true;
        legacyStart = legacy;                      // pre-sign-in local chats -> migrate into this account
        ls.setRaw(K.owner, userId);

        const saved = ls.get(K.outbox);
        outbox = saved && saved.owner === userId ? (saved.ops || []) : [];
        failed = saved && saved.owner === userId ? (saved.failed || []) : [];

        const fresh = normalize();
        if (legacy || fresh.length) {                          // queue everything not yet known to the cloud
            for (const id of legacy ? sessions().filter(s => !s.temporary).map(s => s.id) : fresh) {
                const s = local(id); if (!s) continue;
                enqueue({ t: 'conv', id });
                for (const m of s.messages) if (!m.sy) enqueue({ t: 'msg', id: m.id, c: id });
            }
        }
        host.save(); persistOutbox();

        window.addEventListener('online', onOnline);
        document.addEventListener('visibilitychange', onVisible);
        clearInterval(pollTimer);
        pollTimer = setInterval(() => { if (!document.hidden) pull(); }, 60000);

        await flush();
        await pull({ force: true });
        await Promise.allSettled([api.pullProfile()]);
    },
    stop() {
        window.removeEventListener('online', onOnline);
        document.removeEventListener('visibilitychange', onVisible);
        clearInterval(pollTimer); clearTimeout(retryTimer);
        client = null; userId = null;
    },
    /** Explicit sign-out on this device: try to push first, then forget this user's cached data. */
    async flushForLogout(timeoutMs = 4000) {
        await Promise.race([flush(), new Promise(r => setTimeout(r, timeoutMs))]);
        return outbox.length === 0;
    },
    wipeLocal() {
        ls.del(K.sessions); ls.del(K.active); ls.del(K.outbox); ls.del(K.cursor); ls.del(K.owner); ls.del(K.memOn); ls.del(K.profile);
        outbox = []; failed = []; reconciledAt.clear();
    },

    /** Reconcile one conversation with the cloud (picks up deletions/regenerations from other devices). */
    async openConversation(id) {
        if (!client || !isUuid(id)) return;
        if (Date.now() - (reconciledAt.get(id) || 0) < 20000) return;
        reconciledAt.set(id, Date.now());
        const { data, error } = await client.from('messages').select('id,role,content,created_at').eq('conversation_id', id).order('created_at', { ascending: true }).limit(3000);
        if (error || !data) return;
        const s = local(id); if (!s) return;
        const cloudIds = new Set(data.map(r => r.id));
        const before = s.messages.length;
        s.messages = s.messages.filter(m => !m.sy || cloudIds.has(m.id) || hasPending('msg', m.id));
        let changed = s.messages.length !== before;
        for (const r of data) changed = applyMessage(s, r) || changed;
        if (changed) { s.messages.sort((a, b) => a.at - b.at); host.save(); host.refresh({ activeChanged: host.active() === id }); }
    },

    /* ------------------------------------------------------------ profile */
    async pullProfile() {
        if (!client) return null;
        const { data, error } = await client.from('profiles').select('display_name,profession,about,memory_enabled').eq('id', userId).maybeSingle();
        if (error || !data) return null;
        const hasCloud = data.display_name || data.profession || data.about;
        if (hasCloud && !hasPending('profile', userId)) {
            const p = Object.assign({ name: '', profession: '', about: '' }, ls.get(K.profile) || {});
            p.name = data.display_name ?? p.name; p.profession = data.profession ?? p.profession; p.about = data.about ?? p.about;
            ls.set(K.profile, p); host.profileChanged?.();
        } else if (!hasCloud && !hasPending('profile', userId)) {
            const p = ls.get(K.profile);                         // first sign-in on a device that had a local-only profile: upload it once
            if (legacyStart && p && (p.name || p.profession || p.about)) enqueue({ t: 'profile', id: userId });
        }
        ls.set(K.memOn, data.memory_enabled !== false);
        host.memoryFlagChanged?.();
        return data;
    },
    profileChanged() { enqueue({ t: 'profile', id: userId }); },

    /* ------------------------------------------------------------ memory */
    memoryEnabled() { return ls.get(K.memOn, true) !== false; },
    async setMemoryEnabled(on) {
        ls.set(K.memOn, !!on);
        const { error } = await client.from('profiles').upsert({ id: userId, memory_enabled: !!on }, { onConflict: 'id' });
        if (error) { ls.set(K.memOn, !on); throw error; }
    },
    memory: {
        async list() {
            const { data, error } = await client.from('memories').select('id,content,category,source,created_at,updated_at').order('updated_at', { ascending: false }).limit(500);
            if (error) throw error; return data || [];
        },
        async update(id, content) {
            const text = String(content || '').trim().slice(0, 500);
            if (!text) throw new Error('empty');
            const { error } = await client.from('memories').update({ content: text, source: 'user', updated_at: iso() }).eq('id', id);
            if (error) throw error;
        },
        async remove(id) { const { error } = await client.from('memories').delete().eq('id', id); if (error) throw error; },
        async clearAll() { const { error } = await client.from('memories').delete().eq('user_id', userId); if (error) throw error; },
        /** Asks the server to consider one finished exchange (text only). Fire-and-forget. */
        extract(userText, assistantText, authedFetch) {
            if (!api.memoryEnabled()) return;
            authedFetch('/api/memory', { method: 'POST', headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ action: 'extract', userText: String(userText).slice(0, 2000), assistantText: String(assistantText).slice(0, 4000) }) }).catch(() => {});
        }
    }
};

function onOnline() { retryDelay = 2000; flush().then(() => pull({ force: true })); }
function onVisible() { if (!document.hidden) { pull(); if (outbox.length) scheduleFlush(300); } }

/* ------------------------------------------------------------ push */
const permanent = e => e && e.status >= 400 && e.status < 500 && ![401, 408, 429].includes(e.status);
const authLost = e => e && (e.status === 401 || /jwt|token/i.test(e.message || ''));

async function runBatch(ops) {
    const op = ops[0];
    if (op.t === 'msg') {
        const rows = [];
        for (const o of ops) {
            const s = local(o.c); const m = s?.messages.find(x => x.id === o.id);
            if (!s || s.temporary || !m) continue;
            rows.push({ id: m.id, conversation_id: s.id, user_id: userId, role: m.role === 'user' ? 'user' : 'model', content: textOf(m).slice(0, MAX_TEXT), created_at: iso(m.at) });
        }
        if (rows.length) { const { error } = await client.from('messages').upsert(rows, { onConflict: 'id' }); if (error) throw error; }
        for (const o of ops) { const m = local(o.c)?.messages.find(x => x.id === o.id); if (m) m.sy = 1; }
        return;
    }
    if (op.t === 'conv') {
        const s = local(op.id); if (!s || s.temporary) return;
        const { error } = await client.from('conversations').upsert({
            id: s.id, user_id: userId, title: String(s.title || 'New conversation').slice(0, 200), pinned: !!s.pinned,
            created_at: iso(s.createdAt), updated_at: iso(s.updatedAt), meta_updated_at: iso(s.metaAt)
        }, { onConflict: 'id' });
        if (error) throw error; return;
    }
    if (op.t === 'clear') {
        const s = local(op.id); if (!s) return;
        let r = await client.from('conversations').upsert({
            id: s.id, user_id: userId, title: String(s.title || 'New conversation').slice(0, 200), pinned: !!s.pinned,
            created_at: iso(s.createdAt), updated_at: iso(op.at), meta_updated_at: iso(s.metaAt), cleared_at: iso(op.at)
        }, { onConflict: 'id' });
        if (r.error) throw r.error;
        r = await client.from('messages').delete().eq('conversation_id', op.id).lte('created_at', iso(op.at));
        if (r.error) throw r.error; return;
    }
    if (op.t === 'convdel') {
        let r = await client.from('conversations').upsert({
            id: op.id, user_id: userId, title: 'Deleted', deleted_at: iso(op.at), meta_updated_at: iso(op.at), updated_at: iso(op.at)
        }, { onConflict: 'id' });
        if (r.error) throw r.error;
        r = await client.from('messages').delete().eq('conversation_id', op.id);
        if (r.error) throw r.error; return;
    }
    if (op.t === 'msgdel') { const { error } = await client.from('messages').delete().eq('id', op.id); if (error) throw error; return; }
    if (op.t === 'profile') {
        const p = ls.get(K.profile) || {};
        const patch = { display_name: String(p.name || '').slice(0, 60), profession: String(p.profession || '').slice(0, 100), about: String(p.about || '').slice(0, 1500) };
        const u = await client.from('profiles').update(patch).eq('id', userId).select('id');
        if (u.error) throw u.error;
        if (!u.data?.length) { const { error } = await client.from('profiles').upsert({ id: userId, ...patch }, { onConflict: 'id' }); if (error) throw error; }
    }
}

async function flush() {
    if (!client || !userId) return;
    if (flushing) { again = true; return; }
    flushing = true; clearTimeout(retryTimer);
    if (outbox.length) setState('syncing');
    try {
        while (outbox.length) {
            const batch = [outbox[0]];
            if (batch[0].t === 'msg') for (let i = 1; i < outbox.length && batch.length < MAX_BATCH; i++) { if (outbox[i].t === 'msg') batch.push(outbox[i]); else break; }
            try {
                await runBatch(batch);
                outbox.splice(0, batch.length);
                host.save(); persistOutbox(); retryDelay = 2000;
            } catch (e) {
                if (authLost(e)) { setState('error'); host.authLost?.(); return; }
                if (permanent(e)) { failed.push(...batch.map(o => ({ ...o, err: e.status }))); outbox.splice(0, batch.length); persistOutbox(); continue; }
                throw e;                                           // network / 5xx: keep queue, retry later
            }
        }
        lastSync = Date.now(); setState(failed.length ? 'error' : 'idle');
    } catch {
        setState(navigator.onLine === false ? 'offline' : 'error');
        retryDelay = Math.min(retryDelay * 2, 60000);
        scheduleFlush(retryDelay);
    } finally {
        flushing = false;
        if (again) { again = false; scheduleFlush(300); }
    }
}

/* ------------------------------------------------------------ pull */
function applyMessage(s, r) {
    if (s.clearedAt && ms(r.created_at) <= s.clearedAt) return false;
    const have = s.messages.find(m => m.id === r.id);
    if (have) {
        if (hasPending('msg', r.id)) return false;                  // local edit not pushed yet: local wins
        if (textOf(have) !== r.content) { have.parts = [{ text: r.content }]; have.sy = 1; return true; }
        have.sy = 1; return false;
    }
    s.messages.push({ id: r.id, role: r.role === 'user' ? 'user' : 'model', parts: [{ text: r.content }], at: ms(r.created_at), sy: 1 });
    return true;
}

function applyConversation(c) {
    const s = local(c.id);
    if (c.deleted_at) {
        if (s) {
            if (host.active() === s.id) host.setActive(null);
            host.setSessions(sessions().filter(x => x.id !== s.id));
            dropWhere(o => o.id === c.id || o.c === c.id);
            return { changed: true, activeChanged: true };
        }
        return { changed: false };
    }
    const meta = ms(c.meta_updated_at), upd = ms(c.updated_at), clr = c.cleared_at ? ms(c.cleared_at) : 0;
    if (!s) {
        host.sessions().unshift({ id: c.id, title: c.title || 'New conversation', pinned: !!c.pinned, createdAt: ms(c.created_at), updatedAt: upd, metaAt: meta, clearedAt: clr, messages: [] });
        return { changed: true };
    }
    let changed = false;
    if (meta > (s.metaAt || 0)) { s.title = c.title; s.pinned = !!c.pinned; s.metaAt = meta; changed = true; }
    if (upd > (s.updatedAt || 0)) { s.updatedAt = upd; changed = true; }
    let activeChanged = false;
    if (clr > (s.clearedAt || 0)) {
        s.clearedAt = clr;
        s.messages = s.messages.filter(m => m.at > clr || hasPending('msg', m.id));
        changed = true; activeChanged = host.active() === s.id;
    }
    return { changed, activeChanged };
}

async function pagePull(table, cursorKey, select, apply) {
    const cur = ls.get(K.cursor, {}) || {};
    let since = cur[cursorKey] ? iso(ms(cur[cursorKey]) - OVERLAP_MS) : null;
    let maxSeen = cur[cursorKey] || null, any = false, activeChanged = false;
    for (;;) {
        let q = client.from(table).select(select).order('server_updated_at', { ascending: true }).limit(PAGE);
        if (since) q = q.gt('server_updated_at', since);
        const { data, error } = await q;
        if (error) throw error;
        if (!data?.length) break;
        for (const row of data) { const r = apply(row); if (r?.changed) any = true; if (r?.activeChanged) activeChanged = true; }
        const last = data[data.length - 1].server_updated_at;
        if (!maxSeen || ms(last) > ms(maxSeen)) maxSeen = last;
        since = last;
        if (data.length < PAGE) break;
    }
    if (maxSeen) { cur[cursorKey] = maxSeen; ls.set(K.cursor, cur); }
    return { any, activeChanged };
}

async function pull({ force = false } = {}) {
    if (!client || !userId) return;
    if (!force && Date.now() - lastPull < 15000) return;           // avoid chatty repeat requests
    if (flushing) return;
    lastPull = Date.now();
    try {
        const c = await pagePull('conversations', 'c', '*', applyConversation);
        const m = await pagePull('messages', 'm', 'id,conversation_id,role,content,created_at,server_updated_at', row => {
            let s = local(row.conversation_id);
            if (!s || s.temporary) return { changed: false };
            const changed = applyMessage(s, row);
            if (changed) s.messages.sort((a, b) => a.at - b.at);
            return { changed, activeChanged: changed && host.active() === s.id };
        });
        if (c.any || m.any) { host.save(); host.refresh({ activeChanged: c.activeChanged || m.activeChanged }); }
        lastSync = Date.now(); setState(failed.length ? 'error' : outbox.length ? 'syncing' : 'idle');
    } catch (e) {
        if (authLost(e)) { host.authLost?.(); return; }
        setState(navigator.onLine === false ? 'offline' : 'error');
    }
}

window.AegisCloud = api;
})();
