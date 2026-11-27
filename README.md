# AEGIS

**Adaptive Engine for General Intelligence & Support** — a personal AI assistant.

This repository has two parts that work together:

| Part | Where | What it is |
|---|---|---|
| Web app + backend | `index.html`, `api/`, `core/` | Existing AEGIS. Vercel serverless backend (Groq, Gemini fallback, Whisper, Orpheus). **Unchanged.** |
| Native Android app | `android/` | Kotlin + Jetpack Compose client that talks to the same backend over HTTPS. |

The Android app is only an interface. The AEGIS personality, model routing and all AI provider keys stay on the Vercel backend (`api/chat.js`, `core/*`). No keys are in the APK.

> Note: `core/inpuut.js` and `core/pipeeeline.js` are older copies. Nothing imports them (`api/chat.js` uses `core/input.js` and `core/pipeline.js`). They were left untouched.

---

## 1. Set the backend URL (in the app)

1. Open the app, then **Settings → API server**.
2. Enter your Vercel deployment, e.g. `https://your-project.vercel.app` (HTTPS only; a trailing `/api/chat` is accepted and stripped).
3. Tap **Save**, then **Test connection**. This sends a GET to `/api/chat`; the backend answers `405`, which proves the server is reachable. It does not call any AI model and does not verify your Groq/Gemini keys.

There is deliberately no default URL in the code. If you use Vercel *Deployment Protection*, the production URL must be publicly reachable or requests will get `401`.

## 2. Build the APK on GitHub (phone only)

1. Upload this whole project to your GitHub repository (the `android/` folder and `.github/workflows/android-build.yml` must be in the repo).
2. Open the repo in a browser, then **Actions → Android Build → Run workflow** (it also runs automatically when files under `android/` are pushed).
3. When the run finishes (about 5–10 minutes the first time), open it and download **AEGIS-debug-apk** from *Artifacts*. Unzip it and install `app-debug.apk` (allow "install unknown apps" for your browser/file manager).
4. If a build fails, open the failed step to read the Gradle error. A **build-reports** artifact is uploaded on failure.

The workflow uses JDK 17, the Android SDK (API 35) and Gradle 8.9 installed by the workflow itself, so no Gradle wrapper and no Android Studio are needed.

`.vercelignore` keeps `android/` and `.github/` out of your Vercel deployment so the backend deploy is unaffected.

## 3. Project layout (Android)

```
android/
├── app/src/main/java/com/ajaz/aegis/
│   ├── data/remote/   request/response models + Retrofit API (matches api/chat.js & core/input.js)
│   ├── data/local/    Room database (conversations, messages)
│   ├── data/prefs/    DataStore settings (server URL, model, voice, theme, profile)
│   ├── audio/         microphone recorder, spoken-reply player
│   ├── ui/            chat, history, settings, splash, theme (MVVM + Compose + Material 3)
│   └── util/          server URL validation
├── app/src/main/res/  branding (logo, adaptive icon), themes, splash
└── branding/aegis-logo-original.png   the official logo, byte-identical to the file you supplied
```

It is a single Gradle module with clean package boundaries instead of several modules. That is simpler to build in the cloud and easy to split later.

## 4. Implemented

- Chat with Markdown rendering (headings, lists, code blocks with copy, tables shown monospaced), user/AI bubbles, thinking state, errors with **Retry**, copy response, new conversation.
- **Model info** under each reply (the model label the backend reports) and a real **Steps** panel built from the backend's `activity` events.
- Manual model choice that maps to the backend's `modelOverride` (Auto / Main brain / Fast brain / Gemini).
- **Voice**: microphone recording (runtime permission requested on first use), sent to the backend, transcribed there (Whisper), transcript shown as your message. Optional spoken replies (Orpheus) with pause/resume/stop.
- **History**: Room-backed conversation list, restore, delete, clear all.
- **Settings**: server URL + connection test, model, voice, theme (Dark default / Light / System), optional profile (sent as `userProfile`), clear data, about.
- Branding: official logo, branded splash (system SplashScreen API, then a branded screen), adaptive launcher icon.
- Security: HTTPS only (cleartext blocked), no provider keys in the app, no message logging, backups disabled, permissions only when needed.

## 5. Needs backend support (not implemented / not claimed)

- **Persistent / cloud memory** — the backend has none. The app re-sends the last 20 messages each request; history lives only on the phone.
- **Live streaming of steps/tokens** — the backend returns `activity` only when the reply is complete, so Steps appear after the reply.
- **Authentication** — `/api/chat` is open (CORS `*`, no token). Anyone who knows your URL can use your Groq/Gemini quota. If that matters, add a shared-secret check to `api/chat.js`; the app could then send it as a header.
- **Image attachments** — the backend supports `images`, but the app UI does not send them yet.
- **Reading an old message aloud** — speech is generated only as part of a new request.
- Maths (LaTeX) in replies is shown as plain text.

## 6. Verification status

See the delivery notes: the project has **not** been compiled or run on a device from this environment (no Android SDK or network there), so the first GitHub Actions run is the real build test.
