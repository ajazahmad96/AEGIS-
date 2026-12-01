// Public client configuration for the web app.
// The publishable key is DESIGNED to be public (RLS protects the data).
// Never add secret keys here.
import { supabaseUrl, publishableKey } from '../core/supabase/client.js';

export default function handler(req, res) {
    if (req.method !== 'GET') return res.status(405).json({ error: `Method ${req.method} Not Allowed` });
    const url = supabaseUrl(), key = publishableKey();
    res.setHeader('Cache-Control', 'public, max-age=300');
    if (!url || !key) return res.status(503).json({ error: 'Sign-in is not configured on the server.' });
    return res.status(200).json({ supabaseUrl: url, supabasePublishableKey: key });
}
