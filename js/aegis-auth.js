/* =====================================================================
   AEGIS web · authentication (Supabase Auth, browser side)

   - Session is kept by supabase-js in localStorage (the supported browser
     approach): it survives reloads and browser restarts and refreshes its
     own tokens. Passwords are never stored.
   - Sign-out uses scope "local": it ends THIS browser's session only. Other
     devices (e.g. the Android app) stay signed in.
   - Public config (URL + publishable key) comes from /api/config, which
     reads the Vercel env vars. No keys are hard-coded here.
   ===================================================================== */
(() => {
'use strict';

const $ = (s, r = document) => r.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#039;' }[c]));
const MIN_PASSWORD = 8;

let explicitOut = false, client = null, cb = {}, currentUserId = null, view = 'loading', pendingEmail = '', resendTimer = null, lastNotice = '';

/* ------------------------------------------------------------ errors */
function friendly(err) {
    const code = String(err?.code || err?.error_code || '').toLowerCase();
    const msg = String(err?.message || err?.msg || err || '');
    const m = msg.toLowerCase();
    if (code === 'invalid_credentials' || m.includes('invalid login credentials')) return 'That email or password isn’t right.';
    if (code === 'email_not_confirmed' || m.includes('email not confirmed')) return 'Please verify your email first. Check your inbox for the confirmation link.';
    if (code === 'user_already_exists' || m.includes('already registered') || m.includes('already been registered')) return 'An account with this email already exists. Try signing in instead.';
    if (code === 'weak_password' || m.includes('password should be') || m.includes('weak password')) return `Choose a stronger password (at least ${MIN_PASSWORD} characters, mixing letters and numbers).`;
    if (code === 'same_password' || m.includes('different from the old password')) return 'Choose a password you haven’t used before.';
    if (code.includes('rate_limit') || err?.status === 429 || m.includes('rate limit') || m.includes('too many')) return 'Too many attempts. Please wait a minute and try again.';
    if (code === 'signup_disabled') return 'New sign-ups are turned off.';
    if (code === 'validation_failed' || m.includes('invalid email') || m.includes('unable to validate email')) return 'Enter a valid email address.';
    if (m.includes('failed to fetch') || m.includes('networkerror') || m.includes('load failed') || err?.name === 'TypeError') return 'Can’t reach the server. Check your connection and try again.';
    if (m.includes('expired') || m.includes('invalid or has expired')) return 'That link has expired. Request a new one.';
    return 'Something went wrong. Please try again.';
}

/* ------------------------------------------------------------ views */
const field = (id, label, type, extra = '') =>
    `<div class="field"><label for="${id}">${label}</label><input id="${id}" type="${type}" ${extra}></div>`;
const GOOGLE_BTN = `<button type="button" class="btn ghost press" id="a-google" style="width:100%">Continue with Google</button>`;
const SPLIT = `<div class="auth-or"><span>or</span></div>`;

const VIEWS = {
    loading: () => `<p class="auth-note">Restoring your session…</p>`,
    config: () => `<div class="card"><div class="status bad" id="a-msg">Can’t reach AEGIS right now.</div></div>
        <div class="row-actions" style="padding:0"><button class="btn press" id="a-retry">Try again</button></div>`,
    signin: () => `<form id="a-form" novalidate><div class="card">
        ${field('a-email', 'Email', 'email', 'autocomplete="email" inputmode="email" required')}
        ${field('a-pass', 'Password', 'password', 'autocomplete="current-password" required')}
        <div class="status" id="a-msg" role="alert" hidden></div></div>
        <button class="btn press" id="a-submit" type="submit" style="width:100%">Sign in</button></form>
        ${SPLIT}${GOOGLE_BTN}
        <div class="auth-links"><button type="button" id="a-to-forgot">Forgot password?</button><button type="button" id="a-to-signup">Create account</button></div>`,
    signup: () => `<form id="a-form" novalidate><div class="card">
        ${field('a-email', 'Email', 'email', 'autocomplete="email" inputmode="email" required')}
        ${field('a-pass', 'Password', 'password', `autocomplete="new-password" minlength="${MIN_PASSWORD}" required`)}
        ${field('a-pass2', 'Confirm password', 'password', 'autocomplete="new-password" required')}
        <div class="status" id="a-msg" role="alert" hidden></div></div>
        <button class="btn press" id="a-submit" type="submit" style="width:100%">Create account</button></form>
        ${SPLIT}${GOOGLE_BTN}
        <div class="auth-links"><button type="button" id="a-to-signin">I already have an account</button></div>`,
    verify: () => `<div class="card"><div class="card-row"><div class="grow"><div class="ttl">Check your email</div>
        <div class="sub">We sent a confirmation link to <b>${esc(pendingEmail)}</b>. Open it to verify your address, then sign in. Your account isn’t active until you do.</div></div></div>
        <div class="status" id="a-msg" role="status" hidden></div></div>
        <button class="btn press" id="a-to-signin" style="width:100%">I’ve verified — sign in</button>
        <button class="btn ghost press" id="a-resend" style="width:100%">Resend email</button>
        <div class="auth-links"><button type="button" id="a-to-signup">Use a different email</button></div>`,
    forgot: () => `<form id="a-form" novalidate><div class="card">
        ${field('a-email', 'Email', 'email', 'autocomplete="email" inputmode="email" required')}
        <div class="status" id="a-msg" role="status" hidden></div></div>
        <button class="btn press" id="a-submit" type="submit" style="width:100%">Send reset link</button></form>
        <div class="auth-links"><button type="button" id="a-to-signin">Back to sign in</button></div>`,
    newpass: () => `<form id="a-form" novalidate><div class="card">
        ${field('a-pass', 'New password', 'password', `autocomplete="new-password" minlength="${MIN_PASSWORD}" required`)}
        ${field('a-pass2', 'Confirm new password', 'password', 'autocomplete="new-password" required')}
        <div class="status" id="a-msg" role="alert" hidden></div></div>
        <button class="btn press" id="a-submit" type="submit" style="width:100%">Save new password</button></form>`
};
const SUBTITLE = { loading: '', config: '', signin: 'Sign in to continue', signup: 'Create your AEGIS account', verify: 'Verify your email', forgot: 'Reset your password', newpass: 'Choose a new password' };

function msg(text, kind = 'bad') {
    const el = $('#a-msg'); if (!el) return;
    el.hidden = !text; el.textContent = text || ''; el.className = 'status ' + (kind === 'ok' ? 'ok' : kind === 'bad' ? 'bad' : '');
}
function busy(on, label) {
    const b = $('#a-submit'); if (!b) return;
    b.disabled = on;
    if (label) b.dataset.label = b.dataset.label || b.textContent;
    b.textContent = on ? (label || '…') : (b.dataset.label || b.textContent);
}
const val = id => ($(id)?.value || '');

function show(name, opts = {}) {
    view = name;
    const root = $('#auth'); if (!root) return;
    root.hidden = false; document.documentElement.classList.add('auth-open');
    $('#auth-sub').textContent = SUBTITLE[name] || '';
    $('#auth-view').innerHTML = VIEWS[name]();
    if (opts.email) { const e = $('#a-email'); if (e) e.value = opts.email; }
    if (lastNotice && $('#a-msg')) { msg(lastNotice, opts.noticeKind || 'ok'); lastNotice = ''; }
    wire(name);
    if (name !== 'loading' && name !== 'config') setTimeout(() => ($('#a-email') && !$('#a-email').value ? $('#a-email') : $('#a-pass') || $('#a-email'))?.focus(), 40);
}
function hide() { const r = $('#auth'); if (r) r.hidden = true; document.documentElement.classList.remove('auth-open'); clearInterval(resendTimer); }
const go = (name, opts) => show(name, opts);

function wire(name) {
    $('#a-to-signin')?.addEventListener('click', () => go('signin', { email: pendingEmail || val('#a-email') }));
    $('#a-to-signup')?.addEventListener('click', () => go('signup'));
    $('#a-to-forgot')?.addEventListener('click', () => go('forgot', { email: val('#a-email') }));
    $('#a-google')?.addEventListener('click', signInWithGoogle);
    $('#a-retry')?.addEventListener('click', () => start(cb));
    $('#a-resend')?.addEventListener('click', resend);
    const form = $('#a-form');
    if (form) form.addEventListener('submit', e => { e.preventDefault(); ({ signin: doSignIn, signup: doSignUp, forgot: doForgot, newpass: doNewPass })[name]?.(); });
}

/* ------------------------------------------------------------ actions */
const validEmail = e => /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(e);

async function doSignIn() {
    const email = val('#a-email').trim(), password = val('#a-pass');
    if (!validEmail(email)) return msg('Enter a valid email address.');
    if (!password) return msg('Enter your password.');
    busy(true, 'Signing in…'); msg('');
    try {
        const { data, error } = await client.auth.signInWithPassword({ email, password });
        if (error) throw error;
        if (!isVerified(data.session?.user)) {
            await client.auth.signOut({ scope: 'local' });
            pendingEmail = email; return go('verify');
        }
        // onAuthStateChange (SIGNED_IN) takes it from here
    } catch (e) {
        busy(false);
        if (String(e?.code || '').toLowerCase() === 'email_not_confirmed' || /email not confirmed/i.test(e?.message || '')) { pendingEmail = email; return go('verify'); }
        msg(friendly(e));
    }
}
async function doSignUp() {
    const email = val('#a-email').trim(), p1 = val('#a-pass'), p2 = val('#a-pass2');
    if (!validEmail(email)) return msg('Enter a valid email address.');
    if (p1.length < MIN_PASSWORD) return msg(`Use at least ${MIN_PASSWORD} characters for your password.`);
    if (p1 !== p2) return msg('The two passwords don’t match.');
    busy(true, 'Creating account…'); msg('');
    try {
        const { data, error } = await client.auth.signUp({ email, password: p1, options: { emailRedirectTo: location.origin + '/' } });
        if (error) throw error;
        // Supabase hides "already registered" by returning a user with no identities.
        if (data.user && Array.isArray(data.user.identities) && data.user.identities.length === 0) { busy(false); return msg('An account with this email already exists. Try signing in, or reset your password.'); }
        if (data.session && isVerified(data.session.user)) return;      // confirmation disabled server-side
        if (data.session) await client.auth.signOut({ scope: 'local' }); // never use an unverified session
        pendingEmail = email; go('verify');
    } catch (e) { busy(false); msg(friendly(e)); }
}
async function resend() {
    const btn = $('#a-resend'); if (!btn || btn.disabled) return;
    btn.disabled = true; msg('');
    try {
        const { error } = await client.auth.resend({ type: 'signup', email: pendingEmail, options: { emailRedirectTo: location.origin + '/' } });
        if (error) throw error;
        msg('Email sent again. It can take a minute to arrive — check your spam folder too.', 'ok');
        let left = 30; btn.textContent = `Resend in ${left}s`;
        clearInterval(resendTimer);
        resendTimer = setInterval(() => { left--; if (left <= 0) { clearInterval(resendTimer); btn.disabled = false; btn.textContent = 'Resend email'; } else btn.textContent = `Resend in ${left}s`; }, 1000);
    } catch (e) { btn.disabled = false; msg(friendly(e)); }
}
async function doForgot() {
    const email = val('#a-email').trim();
    if (!validEmail(email)) return msg('Enter a valid email address.');
    busy(true, 'Sending…'); msg('');
    try {
        const { error } = await client.auth.resetPasswordForEmail(email, { redirectTo: location.origin + '/?reset=1' });
        if (error) throw error;
        busy(false);
        msg('If an account exists for that email, a reset link is on its way.', 'ok'); // same answer either way (no account probing)
    } catch (e) { busy(false); msg(friendly(e)); }
}
async function doNewPass() {
    const p1 = val('#a-pass'), p2 = val('#a-pass2');
    if (p1.length < MIN_PASSWORD) return msg(`Use at least ${MIN_PASSWORD} characters.`);
    if (p1 !== p2) return msg('The two passwords don’t match.');
    busy(true, 'Saving…'); msg('');
    try {
        const { error } = await client.auth.updateUser({ password: p1 });
        if (error) throw error;
        history.replaceState({}, '', location.pathname);
        const { data } = await client.auth.getSession();
        if (data.session) await enter(data.session, true);
        cb.toast?.('Password updated.');
    } catch (e) { busy(false); msg(friendly(e)); }
}
async function signInWithGoogle() {
    msg('');
    try {
        const { error } = await client.auth.signInWithOAuth({ provider: 'google', options: { redirectTo: location.origin + '/' } });
        if (error) throw error;
    } catch (e) { msg(friendly(e)); }
}

/* ------------------------------------------------------------ session handling */
const isVerified = u => Boolean(u && (u.email_confirmed_at || u.confirmed_at));

async function enter(session, force = false) {
    if (!session?.user) return;
    if (!isVerified(session.user)) {                 // never treat an unverified account as signed in
        pendingEmail = session.user.email || ''; await client.auth.signOut({ scope: 'local' }); return go('verify');
    }
    if (currentUserId === session.user.id && !force) { hide(); return; }
    currentUserId = session.user.id;
    hide();
    await cb.onSignedIn?.(session);
}
function left(reason) {
    const was = currentUserId; currentUserId = null;
    if (reason) lastNotice = reason;
    show('signin', { noticeKind: reason ? 'bad' : 'ok' });
    if (was) cb.onSignedOut?.(was);
}

async function start(callbacks) {
    cb = callbacks || cb;
    show('loading');
    let cfg;
    try {
        const r = await fetch('/api/config', { cache: 'no-store' });
        if (!r.ok) throw new Error('config');
        cfg = await r.json();
        if (!window.supabase?.createClient) throw new Error('sdk');
    } catch { return show('config'); }

    if (!client) {
        client = window.supabase.createClient(cfg.supabaseUrl, cfg.supabasePublishableKey, {
            auth: { persistSession: true, autoRefreshToken: true, detectSessionInUrl: true, flowType: 'pkce', storageKey: 'aegis-auth' }
        });
        client.auth.onAuthStateChange((event, session) => {
            // never await supabase calls inside this callback (documented deadlock) -> defer
            setTimeout(() => {
                if (event === 'PASSWORD_RECOVERY') return go('newpass');
                if (event === 'SIGNED_OUT') { if (currentUserId) left(explicitOut ? '' : 'You’ve been signed out. Please sign in again.'); explicitOut = false; return; }
                if ((event === 'SIGNED_IN' || event === 'INITIAL_SESSION' || event === 'USER_UPDATED') && session && view !== 'newpass') enter(session);
            }, 0);
        });
    }
    api.client = client;

    // errors coming back from an e-mail / OAuth link
    const params = new URLSearchParams(location.search + '&' + location.hash.replace(/^#/, ''));
    const urlErr = params.get('error_description') || params.get('error');
    if (urlErr) {
        history.replaceState({}, '', location.pathname);
        lastNotice = /expired|invalid/i.test(urlErr) ? 'That link has expired or was already used. Sign in, or request a new one.' : 'Sign-in didn’t complete. Please try again.';
    }
    const wantsReset = params.get('reset') === '1';

    try {
        const { data, error } = await client.auth.getSession();   // restores + refreshes the saved session
        if (error) throw error;
        if (data.session) {
            if (wantsReset) return go('newpass');
            return enter(data.session);
        }
    } catch { /* fall through to login */ }
    show('signin', { noticeKind: urlErr ? 'bad' : 'ok' });
}

/* ------------------------------------------------------------ public API */
const api = {
    client: null,
    start,
    async token() { const { data } = await client.auth.getSession(); return data.session?.access_token || null; },
    async session() { const { data } = await client.auth.getSession(); return data.session || null; },
    /** Account details straight from the authenticated session (never hard-coded). */
    async info() {
        const s = await api.session(); const u = s?.user;
        if (!u) return null;
        const provider = u.app_metadata?.provider || u.identities?.[0]?.provider || 'email';
        return {
            id: u.id, email: u.email || '', provider: provider === 'google' ? 'Google' : 'Email',
            verified: isVerified(u), expiresAt: s.expires_at ? s.expires_at * 1000 : null
        };
    },
    /** Signs out THIS browser only; other devices keep their own sessions. */
    async signOut() { explicitOut = true; await client.auth.signOut({ scope: 'local' }); },
    /** The server rejected our token even after a refresh: end the local session and show sign-in. */
    async forceLogin() { await client.auth.signOut({ scope: 'local' }).catch(() => {}); },
    /** fetch() with the bearer token; one silent refresh + retry on 401. */
    async authedFetch(url, init = {}) {
        const send = async token => fetch(url, { ...init, headers: { ...(init.headers || {}), Authorization: `Bearer ${token}` } });
        let token = await api.token();
        if (!token) { left('Your session has ended. Please sign in again.'); throw Object.assign(new Error('Not signed in'), { status: 401 }); }
        let res = await send(token);
        if (res.status === 401) {
            const { data, error } = await client.auth.refreshSession();
            if (error || !data.session) { await client.auth.signOut({ scope: 'local' }).catch(() => {}); left('Your session has expired. Please sign in again.'); return res; }
            res = await send(data.session.access_token);
            if (res.status === 401) { await client.auth.signOut({ scope: 'local' }).catch(() => {}); left('Your session has expired. Please sign in again.'); }
        }
        return res;
    },
    friendly
};
window.AegisAuth = api;
})();
