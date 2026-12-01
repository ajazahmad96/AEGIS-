import { applyCors } from '../core/cors.js';
import { authenticate, AuthError } from '../core/supabase/client.js';
import { extractMemories } from '../core/memory.js';
import { logDiagnostic } from '../core/errors.js';

// POST /api/memory  { action: "extract", userText, assistantText }
// Called by the apps after a finished reply in a NORMAL (non-temporary) chat.
// Memory viewing/editing/deleting goes straight to Supabase under RLS.
export default async function handler(req, res) {
    if (!applyCors(req, res)) return res.status(403).json({ error: 'Origin not allowed.' });
    if (req.method === 'OPTIONS') return res.status(204).end();
    if (req.method !== 'POST') return res.status(405).json({ error: `Method ${req.method} Not Allowed` });

    let auth;
    try { auth = await authenticate(req); }
    catch (e) {
        if (e instanceof AuthError) return res.status(e.status).json({ error: e.userMessage, code: e.code });
        return res.status(401).json({ error: 'Please sign in to use AEGIS.', code: 'unauthorized' });
    }

    const { action, userText, assistantText } = req.body || {};
    if (action !== 'extract' || typeof userText !== 'string' || typeof assistantText !== 'string') {
        return res.status(400).json({ error: 'Invalid request.' });
    }
    try {
        const saved = await extractMemories({ token: auth.token, userId: auth.user.id, userText, assistantText });
        return res.status(200).json({ saved });
    } catch (e) {
        logDiagnostic('memory_endpoint_failed', { message: e?.message });
        return res.status(200).json({ saved: 0 });   // memory is best-effort and must never break chat
    }
}
