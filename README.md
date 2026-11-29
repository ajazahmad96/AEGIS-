# AEGIS

**Adaptive Engine for General Intelligence & Support** — a personal AI assistant.

| Part | Where | What it is |
|---|---|---|
| Web app + backend | `index.html`, `api/`, `core/` | Vercel serverless backend (Groq, Gemini fallback, Whisper, Orpheus) and the web client. **Backend unchanged.** |
| Native Android app | `android/` | Kotlin + Jetpack Compose client for the same backend, over HTTPS. |
| Shared brand & icon assets | `assets/`, `tools/` | SVG logo/icon masters, the AEGIS icon family, and the scripts that generate every platform asset from them. |

The apps are only interfaces. AEGIS's personality, model routing and all provider keys stay on the Vercel backend (`api/chat.js`, `core/*`). No keys are in the web page or the APK.

> `core/inpuut.js` and `core/pipeeeline.js` are older copies; nothing imports them. They were left untouched.

---

## What's in version 2.0

A full visual and interaction redesign of both clients (light theme by default, dark and system themes available), shared design tokens, the official logo as true vector artwork, a native splash, a redesigned drawer/settings, and a single custom icon family.

- **Home**: AEGIS header, logo, time-based greeting ("Good morning/afternoon/evening/night, Ajaz"), three quick prompts (they fill the composer; they do not auto-send), pill composer with attach / microphone / voice-mode buttons, and a Temporary-chat toggle (a chat that is never saved).
- **Chat**: plain-text AI replies (no bubble), user bubbles, scroll fade under the header, adaptive composer card, dynamic action button (Send / Stop / Voice mode), Stop keeps what was already shown.
- **Drawer** (Home and Chat share one component): opens to about half width, drag right for full width, drag left to close, scrim, hamburger turns into a back arrow. Pinned chats first, then newest first. Search. "Chat" button and Settings.
- **Conversation menu** (⋮): Rename, Pin/Unpin, Share, Export (.md), Clear, Delete.
- **Settings**: Profile, Customize AEGIS (custom instructions + model), Appearance (theme, animations), General (server), Voice, Privacy & Safety (export/clear), About, plus settings search.
- **Voice**: *microphone* = voice input (your speech is transcribed, the answer arrives as text; optionally spoken). *Waveform* = voice mode (the answer is spoken; states: Listening → Thinking → Speaking → Your turn).
- **Motion**: Normal / Reduced / System; reduced motion removes movement everywhere (including the splash).
- **Markdown** (web + Android): headings, lists (nested, tasks), tables, code blocks with copy, quotes, rules, links. Web also renders maths with KaTeX; Android shows maths as styled LaTeX source.

## Brand assets

`assets/branding/` holds the vector masters, traced from the supplied PNGs (no embedded raster):

- `aegis-logo.svg` — the logo, four separate pieces, three facet tones. Traced silhouette matches the supplied logo at 98.9 % pixel overlap.
- `aegis-icon.svg` — white mark on the blue app-icon tile (99.2 % overlap).
- `apple-touch-icon.png` — the one raster file, required by iOS home screens, rendered from the SVG.

`assets/icons/` is the custom icon family (24×24 grid, 1.75 stroke, round caps) used by web and Android.

To regenerate everything after changing a master:

```bash
python3 tools/trace_brand.py <logo.png> <icon.png>   # only if the source artwork changes
python3 tools/gen_assets.py                          # web sprite blocks + Android vectors/Kotlin
```

`gen_assets.py` rewrites the generated blocks inside `index.html` (between `AEGIS:…:START/END` markers) and these Android files: `drawable/aegis_logo.xml`, `ic_launcher_*.xml`, `ui/brand/AegisLogoData.kt`, `ui/brand/AegisIcons.kt`. Do not edit those by hand.

## Web

Static page served by Vercel; same `/api/chat` as before. Open `index.html` through any static server (or deploy). `?nosplash` skips the splash for testing.

## Android — build the APK from your phone

1. Upload the project to GitHub (`android/` and `.github/workflows/android-build.yml` must be in the repo).
2. **Actions → Android Build → Run workflow** (it also runs on pushes that touch `android/`).
3. Download **AEGIS-debug-apk** from the run's Artifacts, unzip, install `app-debug.apk`.
4. In the app: **Settings → General → Vercel base URL**, save, **Test connection**.

There is no default URL in the code. `.vercelignore` keeps `android/`, `.github/` and `tools/` out of your Vercel deployment.

## Needs backend support (not implemented / not claimed)

- **Image generation** — the backend only understands/describes images. "Create an image" starts a normal chat prompt; AEGIS will tell you what it can actually do.
- **Persistent / cloud memory, plugins** — none exist in the backend, so Settings does not show them.
- **Live token streaming** — the backend returns the whole reply at once. Both apps *reveal* the finished reply progressively; Stop keeps the part already shown.
- **Authentication** — `/api/chat` is open (CORS `*`, no token). Anyone who knows your URL can use your Groq/Gemini quota.
- **Attachments other than images** — the backend accepts up to 3 images; no documents.
- **Reading an old message aloud** — speech is generated only as part of a new request.

## Verification status

See the delivery notes. The web client was exercised in a real Chromium browser (flows, gestures, voice with a real MediaRecorder, screenshots). The Android project could not be compiled in the authoring environment (no Android SDK / network), so the first GitHub Actions run is its real build test.
