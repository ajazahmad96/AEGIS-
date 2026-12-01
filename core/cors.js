// =========================================================
// AEGIS · CORS
//
// Browsers: only the AEGIS web origin (this deployment's own host) and
// origins listed in ALLOWED_ORIGINS (comma separated, e.g. a custom domain)
// may call the API. Native clients (Android) send no Origin header and do
// not use CORS, so they are unaffected.
// =========================================================

function allowedOrigins(req) {
    const set = new Set();
    const host = req.headers['x-forwarded-host'] || req.headers.host;
    if (host) set.add(`https://${String(host).split(',')[0].trim()}`);

    for (const raw of String(process.env.ALLOWED_ORIGINS || '').split(',')) {
        const o = raw.trim().replace(/\/+$/, '');
        if (o) set.add(o);
    }
    if (process.env.VERCEL_PROJECT_PRODUCTION_URL) {
        set.add(`https://${process.env.VERCEL_PROJECT_PRODUCTION_URL}`);
    }
    if (process.env.VERCEL_ENV !== 'production') {   // local `vercel dev`
        set.add('http://localhost:3000');
        set.add('http://127.0.0.1:3000');
    }
    return set;
}

/**
 * Sets CORS headers. Returns false when a browser Origin is present but not allowed
 * (the caller should answer 403).
 */
export function applyCors(req, res) {
    res.setHeader('Vary', 'Origin');
    const origin = req.headers.origin;
    if (!origin) return true;                                   // native app / same-origin GET / curl
    if (!allowedOrigins(req).has(origin)) return false;

    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type, Accept');
    res.setHeader('Access-Control-Max-Age', '600');
    return true;
}
