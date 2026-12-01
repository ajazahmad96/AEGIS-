// Server-side tests (Node's built-in runner):  node --test tests/
// All network calls are mocked: nothing here talks to Supabase or any AI provider.
import test from 'node:test';
import assert from 'node:assert/strict';

process.env.SUPABASE_URL = 'https://example-project.supabase.co';
process.env.SUPABASE_PUBLISHABLE_KEY = 'sb_publishable_TEST';
process.env.GROQ_API_KEY = 'groq-test';
process.env.VERCEL_ENV = 'production';

const USER = { id: '11111111-1111-4111-8111-111111111111', email: 'a@example.com', email_confirmed_at: '2026-01-01T00:00:00Z', app_metadata: { provider: 'email' } };
let calls, memRows, memoryEnabled, extractionReply;

function installFetch() {
    calls = [];
    globalThis.fetch = async (url, init = {}) => {
        const u = String(url); const h = init.headers || {};
        calls.push({ url: u, method: init.method || 'GET', headers: h, body: init.body });
        const json = (obj, status = 200) => new Response(JSON.stringify(obj), { status, headers: { 'content-type': 'application/json' } });
        if (u.includes('/auth/v1/user')) {
            const t = String(h.Authorization || '').replace('Bearer ', '');
            if (t === 'good') return json(USER);
            if (t === 'unverified') return json({ ...USER, email_confirmed_at: null, confirmed_at: null });
            if (t === 'expired') return json({ code: 401, msg: 'invalid JWT: token is expired' }, 401);
            return json({ code: 401, msg: 'invalid JWT' }, 401);
        }
        if (u.includes('/rest/v1/profiles')) return json([{ memory_enabled: memoryEnabled }]);
        if (u.includes('/rest/v1/memories')) {
            if ((init.method || 'GET') === 'POST') return new Response(null, { status: 201 });
            return json(memRows);
        }
        if (u.includes('api.groq.com')) {
            const body = JSON.parse(init.body);
            const sys = body.messages[0].content;
            const text = sys.includes('finished chat exchange') ? extractionReply : 'Hello from AEGIS';
            return json({ choices: [{ message: { content: text } }], usage: {} });
        }
        throw new Error('unexpected fetch ' + u);
    };
}

function mockRes() {
    const r = { statusCode: 200, headers: {}, body: undefined, ended: false };
    r.setHeader = (k, v) => { r.headers[k.toLowerCase()] = v; };
    r.status = (c) => { r.statusCode = c; return r; };
    r.json = (o) => { r.body = o; r.ended = true; return r; };
    r.end = () => { r.ended = true; return r; };
    return r;
}
const req = (over = {}) => ({ method: 'POST', headers: { host: 'aegis.example.app', ...(over.headers || {}) }, body: over.body, ...(over.method ? { method: over.method } : {}) });
const chatBody = (text) => ({ contents: [{ role: 'user', parts: [{ text }] }], images: [], userId: 'attacker-id' });

const { default: chat } = await import('../api/chat.js');
const { default: memoryApi } = await import('../api/memory.js');
const { default: config } = await import('../api/config.js');
const { looksSensitive } = await import('../core/memory.js');

test.beforeEach(() => {
    installFetch();
    memoryEnabled = true;
    memRows = [
        { id: 'm1', content: 'User prefers concise answers in Hinglish', category: 'preference', updated_at: '2026-01-02T00:00:00Z' },
        { id: 'm2', content: 'User is building an Android app called Kahani', category: 'project', updated_at: '2026-01-01T00:00:00Z' }
    ];
    extractionReply = '{"memories":[]}';
});

test('GET stays an unauthenticated 405 (connection test keeps working)', async () => {
    const res = mockRes(); await chat(req({ method: 'GET' }), res);
    assert.equal(res.statusCode, 405);
});

test('POST without a token is rejected with 401', async () => {
    const res = mockRes(); await chat(req({ body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 401); assert.equal(res.body.code, 'unauthorized');
    assert.ok(!calls.some(c => c.url.includes('groq')), 'AI provider must not be called');
});

test('invalid token -> 401, expired token -> 401 session_expired, unverified -> 403', async () => {
    let res = mockRes(); await chat(req({ headers: { authorization: 'Bearer nonsense' }, body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 401); assert.equal(res.body.code, 'unauthorized');
    res = mockRes(); await chat(req({ headers: { authorization: 'Bearer expired' }, body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 401); assert.equal(res.body.code, 'session_expired');
    res = mockRes(); await chat(req({ headers: { authorization: 'Bearer unverified' }, body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 403); assert.equal(res.body.code, 'email_not_verified');
});

test('valid token: user id comes from the verified token, memory queries use the USER jwt, only relevant memories reach the model', async () => {
    const res = mockRes();
    await chat(req({ headers: { authorization: 'Bearer good' }, body: chatBody('Can you answer in hinglish please, keep it concise?') }), res);
    assert.equal(res.statusCode, 200, JSON.stringify(res.body));
    const memCall = calls.find(c => c.url.includes('/rest/v1/memories'));
    assert.ok(memCall.url.includes(`user_id=eq.${USER.id}`), 'must filter on the verified id');
    assert.ok(!memCall.url.includes('attacker-id'));
    assert.equal(memCall.headers.Authorization, 'Bearer good');
    assert.equal(memCall.headers.apikey, 'sb_publishable_TEST');
    for (const c of calls.filter(c => c.url.includes('supabase.co'))) {
        assert.ok(!/service_role/i.test(JSON.stringify(c.headers)), 'service_role must never be used');
    }
    const groq = calls.find(c => c.url.includes('groq'));
    const sys = JSON.parse(groq.body).messages[0].content;
    assert.ok(sys.includes('Hinglish'), 'relevant memory injected');
    assert.ok(!sys.includes('Kahani'), 'irrelevant memory NOT injected');
});

test('memory disabled: nothing is retrieved or injected', async () => {
    memoryEnabled = false;
    const res = mockRes();
    await chat(req({ headers: { authorization: 'Bearer good' }, body: chatBody('answer in hinglish and concise') }), res);
    assert.equal(res.statusCode, 200);
    assert.ok(!calls.some(c => c.url.includes('/rest/v1/memories')));
    const sys = JSON.parse(calls.find(c => c.url.includes('groq')).body).messages[0].content;
    assert.ok(!sys.includes('RELEVANT MEMORIES'));
});

test('CORS: foreign origin blocked, own origin allowed, preflight answered, native (no Origin) allowed', async () => {
    let res = mockRes(); await chat(req({ method: 'POST', headers: { origin: 'https://evil.example', authorization: 'Bearer good' }, body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 403); assert.equal(res.headers['access-control-allow-origin'], undefined);
    res = mockRes(); await chat(req({ method: 'OPTIONS', headers: { origin: 'https://aegis.example.app' } }), res);
    assert.equal(res.statusCode, 204); assert.equal(res.headers['access-control-allow-origin'], 'https://aegis.example.app');
    assert.match(res.headers['access-control-allow-headers'], /Authorization/);
    assert.ok(!res.headers['access-control-allow-credentials']);
    res = mockRes(); await chat(req({ headers: { authorization: 'Bearer good' }, body: chatBody('hi') }), res);
    assert.equal(res.statusCode, 200);
    process.env.ALLOWED_ORIGINS = 'https://custom.example.org/';
    res = mockRes(); await chat(req({ method: 'OPTIONS', headers: { origin: 'https://custom.example.org' } }), res);
    assert.equal(res.statusCode, 204); delete process.env.ALLOWED_ORIGINS;
});

test('/api/memory requires auth', async () => {
    const res = mockRes(); await memoryApi(req({ body: { action: 'extract', userText: 'x'.repeat(30), assistantText: 'ok' } }), res);
    assert.equal(res.statusCode, 401);
});

test('memory extraction: saves only stable, non-sensitive, non-duplicate memories, owned by the verified user', async () => {
    extractionReply = JSON.stringify({ memories: [
        { content: 'User is building an Android app called Kahani', category: 'project' },          // duplicate of m2
        { content: 'User password is hunter2hunter2', category: 'fact' },                              // sensitive
        { content: 'User prefers dark mode in every app they use', category: 'preference' },           // ok
        { content: 'The weather is nice today', category: 'fact' }                                      // not about the user
    ] });
    const res = mockRes();
    await memoryApi(req({ headers: { authorization: 'Bearer good' }, body: { action: 'extract', userId: 'attacker-id', userText: 'I prefer dark mode in every app I use, remember that.', assistantText: 'Sure!' } }), res);
    assert.equal(res.statusCode, 200); assert.equal(res.body.saved, 1);
    const post = calls.find(c => c.url.includes('/rest/v1/memories') && c.method === 'POST');
    const rows = JSON.parse(post.body);
    assert.equal(rows.length, 1); assert.equal(rows[0].user_id, USER.id); assert.match(rows[0].content, /dark mode/);
    assert.equal(post.headers.Authorization, 'Bearer good');
});

test('memory extraction does nothing when memory is disabled, or for trivial text', async () => {
    memoryEnabled = false;
    let res = mockRes();
    await memoryApi(req({ headers: { authorization: 'Bearer good' }, body: { action: 'extract', userText: 'I prefer dark mode in every app I use.', assistantText: 'ok' } }), res);
    assert.equal(res.body.saved, 0);
    assert.ok(!calls.some(c => c.url.includes('groq')), 'model not even called');
    memoryEnabled = true; calls.length = 0;
    res = mockRes();
    await memoryApi(req({ headers: { authorization: 'Bearer good' }, body: { action: 'extract', userText: 'hi', assistantText: 'hello' } }), res);
    assert.equal(res.body.saved, 0);
});

test('sensitive filter', () => {
    for (const t of ['User password is abc', 'User card 4111 1111 1111 1111', 'User takes medication daily', 'User api key sk_live_x'])
        assert.ok(looksSensitive(t), t);
    assert.ok(!looksSensitive('User prefers concise answers'));
});

test('/api/config exposes only the public URL + publishable key', () => {
    const res = mockRes(); config({ method: 'GET', headers: {} }, res);
    assert.equal(res.statusCode, 200);
    assert.deepEqual(Object.keys(res.body).sort(), ['supabasePublishableKey', 'supabaseUrl']);
    assert.equal(res.body.supabasePublishableKey, 'sb_publishable_TEST');
});
