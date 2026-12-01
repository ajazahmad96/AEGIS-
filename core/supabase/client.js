// =========================================================
// AEGIS · Supabase server helpers (no SDK, no secrets)
//
// Only the PUBLISHABLE key is used here. Every database call is made
// WITH THE CALLER'S OWN ACCESS TOKEN, so Postgres Row Level Security
// decides what the caller can see. The service_role key is never used.
//
// Env (Vercel):  SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY
// =========================================================

import { createHash } from 'node:crypto';

export class AuthError extends Error {
    constructor(code, userMessage, status = 401) {
        super(code);
        this.code = code;
        this.userMessage = userMessage;
        this.status = status;
    }
}

export const supabaseUrl = () => String(process.env.SUPABASE_URL || '').trim().replace(/\/+$/, '');
export const publishableKey = () =>
    String(process.env.SUPABASE_PUBLISHABLE_KEY || process.env.SUPABASE_ANON_KEY || '').trim();

export function isSupabaseConfigured() {
    return Boolean(supabaseUrl() && publishableKey());
}

// Small in-memory cache so a burst of requests does not hit Auth every time.
// 30 s is short enough that a revoked session stops working almost at once.
const CACHE_TTL_MS = 30_000;
const CACHE_MAX = 200;
const cache = new Map();

const fingerprint = (token) => createHash('sha256').update(token).digest('hex');

/**
 * Verifies an access token by asking Supabase Auth (GET /auth/v1/user).
 * This is the officially supported server-side check: it validates the
 * signature, expiry AND that the session has not been revoked.
 * Returns { id, email, provider, emailVerified } or throws AuthError.
 */
export async function verifyAccessToken(token) {
    if (!isSupabaseConfigured()) {
        throw new AuthError('auth_not_configured', 'Sign-in is not set up on the server yet.', 500);
    }
    if (!token || typeof token !== 'string' || token.length > 4096) {
        throw new AuthError('unauthorized', 'Please sign in to use AEGIS.');
    }

    const fp = fingerprint(token);
    const hit = cache.get(fp);
    if (hit && hit.exp > Date.now()) return hit.user;

    let response;
    try {
        const ctl = new AbortController();
        const timer = setTimeout(() => ctl.abort(), 8000);
        response = await fetch(`${supabaseUrl()}/auth/v1/user`, {
            headers: { apikey: publishableKey(), Authorization: `Bearer ${token}` },
            signal: ctl.signal
        }).finally(() => clearTimeout(timer));
    } catch {
        throw new AuthError('auth_unreachable', 'Could not verify your session. Please try again.', 503);
    }

    if (response.status === 401 || response.status === 403) {
        const body = await response.json().catch(() => ({}));
        const text = `${body?.msg || ''} ${body?.message || ''} ${body?.error_description || ''}`.toLowerCase();
        if (text.includes('expired')) {
            throw new AuthError('session_expired', 'Your session has expired. Please sign in again.');
        }
        throw new AuthError('unauthorized', 'Please sign in to use AEGIS.');
    }
    if (!response.ok) {
        throw new AuthError('auth_unreachable', 'Could not verify your session. Please try again.', 503);
    }

    const u = await response.json().catch(() => null);
    if (!u?.id) throw new AuthError('unauthorized', 'Please sign in to use AEGIS.');

    // Never treat an unverified e-mail account as fully verified.
    if (!u.email_confirmed_at && !u.confirmed_at) {
        throw new AuthError('email_not_verified', 'Please verify your email address first.', 403);
    }

    const user = {
        id: u.id,
        email: u.email || null,
        provider: u.app_metadata?.provider || 'email',
        emailVerified: true
    };
    if (cache.size >= CACHE_MAX) cache.delete(cache.keys().next().value);
    cache.set(fp, { user, exp: Date.now() + CACHE_TTL_MS });
    return user;
}

/** Reads "Authorization: Bearer <jwt>" and verifies it. */
export async function authenticate(req) {
    const header = String(req.headers?.authorization || '');
    const match = /^Bearer\s+(\S+)$/i.exec(header);
    if (!match) throw new AuthError('unauthorized', 'Please sign in to use AEGIS.');
    const token = match[1];
    const user = await verifyAccessToken(token);
    return { user, token };
}

/**
 * PostgREST call made as the signed-in user (RLS applies).
 * Returns parsed JSON (or null for empty bodies). Throws Error with .status on failure.
 */
export async function userRest(token, path, { method = 'GET', body, headers = {}, timeoutMs = 8000 } = {}) {
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), timeoutMs);
    try {
        const response = await fetch(`${supabaseUrl()}/rest/v1/${path}`, {
            method,
            headers: {
                apikey: publishableKey(),
                Authorization: `Bearer ${token}`,
                'Content-Type': 'application/json',
                ...headers
            },
            body: body === undefined ? undefined : JSON.stringify(body),
            signal: ctl.signal
        });
        if (!response.ok) {
            const err = new Error(`rest_${response.status}`);
            err.status = response.status;
            throw err;
        }
        const text = await response.text();
        return text ? JSON.parse(text) : null;
    } finally {
        clearTimeout(timer);
    }
}
