# Jarvis Feature & Improvement Planning

> **Status:** Draft — Living plan (open for additional items)
> **Created:** 2026-12-31
> **Last Updated:** 2026-12-31
> **Project:** `com.jarvis.assistant` (`minSdk 26`, `compileSdk`/`targetSdk 34`, Gemini Live)
> **Reference Repo:** [`fundotinc/joyride`](https://github.com/fundotinc/joyride.git) (MIT License — analyzed for Android Accessibility, input, overlay, gesture, latency, and safety patterns)

---

## 0. User Context, Goals & Decisions Log

- **Primary Priority Order (Set by User):**
  1. **Priority #1 — Full Bug & Problem Audit + Fix (`[P0]`):** Thoroughly audit the entire Jarvis codebase and fix every bug and problem first (stability & build health first).
  2. **Priority #2 — Response Speed (`[P7]`):** Fix extreme response/action slowness — the user's main reason for this overhaul (react and start screen actions quickly, ideally while still speaking).
- **Stay on Gemini (Not ChatGPT):** Clarified that Jarvis continues using **Google Gemini Live** (no switch to OpenAI/ChatGPT Skydive backend).
- **Auto Mode Model Fallback (`[P9]`):** Automatically switch to whichever Gemini model IS supported if the current model fails/is rejected/hits limits.
- **Plan Tier:** User is already on a **Pro plan**.
- **No Self-Managed Backend Server:** User does **not** want to run or manage custom backend servers / CLI server commands — prioritize **zero-backend, direct Android client** upgrades first.
- **Workflow Preference:** Maintain this `PLANNING.md` as a living document; continue appending new ideas before jumping into implementation.
- **Compatibility Rule:** Preserve `minSdk 26` (Android 8.0+); gate newer Android APIs (API 33 `InputMethod`, API 34 `isAccessibilityDataSensitive`) with `Build.VERSION.SDK_INT` checks.

---

## 1. Jarvis vs. Joyride Snapshot

| Area | Jarvis (Current) | Joyride (Reference) |
|---|---|---|
| **AI & Screen Stream** | Gemini Live WebSocket, ~1 FPS JPEG (768px) via `ScreenCaptureManager.kt` | OpenAI Skydive WebRTC, 30 FPS H.264 + STIME SEI timestamps |
| **Text Typing** | `ACTION_SET_TEXT` + clipboard paste fallback in `JarvisAccessibilityService.kt` | Android 13+ Accessibility `InputMethod` (`commitText`) + `LegacyEditor` (no clipboard usage) |
| **Overlay & HUD** | `TYPE_APPLICATION_OVERLAY` (WebView avatar + task pill in `TaskProgressOverlay.kt`, requires `SYSTEM_ALERT_WINDOW`) | `TYPE_ACCESSIBILITY_OVERLAY` (non-touchable pointer, ink strokes, captions, end pill) |
| **Touch & Drag** | Basic `GestureDescription` + `continueStroke` | Held-pointer state machine (`gesture_id`, `down`/`move`/`up`/`cancel`, hold-expiry timer) |
| **Safety & Guardrails** | No `isPassword` / `isAccessibilityDataSensitive` / PermissionController blocklist / touch-interrupt fencing | Password & sensitive-field blocking, system dialog blocklist, `TYPE_TOUCH_INTERACTION_START` interrupt, epoch fencing |
| **Entry Points** | `MainActivity` / Foreground Service | Quick Settings `TileService`, 1×1 Home `AppWidget`, Session Limit, Mic Mute |

---

## 2. Planned Features & Priorities

### [P0] Full Codebase Bug & Problem Audit + Fix (Priority #1)
- **Priority:** #1 (Must be done FIRST — before speed/feature additions)
- **Goal:** Systematically audit every module in Jarvis and fix all real bugs, broken configs, crashes, race conditions, and regressions.
- **Areas to Audit & Fix:**
  - [ ] **Build & Gradle Health:** Resolve issues logged in `checkpoint.md` (Hilt plugin / repository config, Compose migration leftovers, SDK/JDK compatibility).
  - [ ] **Gemini Networking & Tool Calls:** WebSocket lifecycle, reconnect loops, setup rejection handling, model ID mismatches (`GeminiLiveModels.kt` vs `GeminiLiveWebSocket.kt`).
  - [ ] **Audio / Voice / Sleep Pipeline:** Mic routing, headset audio, echo/barge-in, Vosk wake-word handling, foreground service lifecycle.
  - [ ] **Accessibility & Screen Interaction:** Node recycling/stale refs, null roots, `ACTION_SET_TEXT` / gesture failures, `JarvisAccessibilityService.kt`, `ScreenCaptureManager.kt`, `VisualTaskOrchestrator.kt`.
  - [ ] **UI / Settings / Permissions / Security:** Crashes, permission flows, overlay issues, API key validation, `AndroidManifest.xml` declarations.
  - [ ] Produce a concise bug list (severity, file/line, root cause, fix) and verify fixes with build + tests before moving to Phase 2.

---

### [P1] No-Clipboard Typing via Accessibility IME (`flagInputMethodEditor`)
- **Priority:** High
- **API Guard:** Android 13+ (`Build.VERSION.SDK_INT >= 33`) for `onCreateInputMethod()` / `commitText()`; keep safe fallback (`LegacyEditor`-style `ACTION_SET_TEXT` / selection / `ACTION_FOCUS`) for API 26–32.
- **Jarvis Target Files:**
  - `app/src/main/res/xml/accessibility_service_config.xml` (add `flagInputMethodEditor`)
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt` (replace clipboard-first fallback in `smartTypeText`)
- **Joyride Reference:** `SkydiveEditor.kt`, `LegacyEditor.kt`, `accessibility.xml`
- **Goals:**
  - [ ] Type directly into rich-text editors (e.g., Samsung Notes, WebViews, messaging apps) via `InputConnection.commitText()`.
  - [ ] Avoid overwriting the user's clipboard.
  - [ ] Support safe field navigation (`Tab`, `Enter`, `Backspace`, `Delete`, `Ctrl+A`, arrows) via `performEditorAction()` / `sendKeyEvent()`.
  - [ ] Guard `Tab` / `Enter` so they never accidentally trigger Send / Go / Done when only navigating fields.
  - [ ] Never retry an uncertain edit blindly (preserve idempotency).
  - [ ] Handle virtual/host editor bindings safely without leaking across window changes.

### [P2] Stale-Window Generation Fencing & User-Interrupt
- **Priority:** High
- **API Guard:** API 26+
- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt`
  - `app/src/main/res/xml/accessibility_service_config.xml` (listen to `typeTouchInteractionStart` / window changes)
  - `app/src/main/java/com/jarvis/assistant/vision/VisualTaskOrchestrator.kt`
  - `app/src/main/java/com/jarvis/assistant/automation/agent/AgentTaskEngine.kt`
- **Joyride Reference:** `SkydiveForeground.kt` (`generation`, `observe()`, `interruptInput()`), `SkydiveWindows.kt`, `ResizeFence` in `SkydiveVideo.kt`
- **Goals:**
  - [ ] Track an incrementing `generation` / epoch counter tied to the current focused window, display bounds/rotation, and target app.
  - [ ] Invalidate pending actions immediately on `TYPE_TOUCH_INTERACTION_START` (user takes over), app switch, window resize, or screen rotation.
  - [ ] Tag captured screen frames/snapshots with the `generation` epoch and reject actions computed from stale epochs.
  - [ ] Cancel any in-flight gestures when `generation` changes.

### [P3] Accessibility Security & Sensitive-Field Guardrails
- **Priority:** High
- **API Guard:** `isPassword` / `InputType` mask (API 26+), `isAccessibilityDataSensitive` (API 34+ with `Build.VERSION.SDK_INT >= 34`).
- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt`
  - `app/src/main/java/com/jarvis/assistant/security/SecurityManager.kt`
- **Joyride Reference:** `SkydiveWindows.kt` (`navigationAllowed`, `EditNode.sensitive`), `SkydiveEditor.kt` (`sensitive()`)
- **Goals:**
  - [ ] Block automated typing/reading on password fields (`isPassword`, `TYPE_TEXT_VARIATION_PASSWORD`, `TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`, `TYPE_TEXT_VARIATION_WEB_PASSWORD`, `TYPE_NUMBER_VARIATION_PASSWORD`).
  - [ ] Respect `isAccessibilityDataSensitive` on Android 14+ (API 34+).
  - [ ] Block automated navigation/clicks on sensitive system dialogs:
    - `com.android.permissioncontroller` / `com.google.android.permissioncontroller`
    - `com.android.packageinstaller` / `com.google.android.packageinstaller`
  - [ ] Allow `com.android.systemui` only for explicit navigation panels (notification shade, Quick Settings, volume panel) — never confirmation dialogs.
  - [ ] Pause/stop automated control immediately when screen locks (`KeyguardManager.isKeyguardLocked`) or turns non-interactive.

### [P4] Non-Touchable Visual Cursor, Ink Annotations & Captions (`TYPE_ACCESSIBILITY_OVERLAY`)
- **Priority:** Medium
- **API Guard:** API 26+ (for `TYPE_ACCESSIBILITY_OVERLAY`; check cutout/insets APIs with SDK guards)
- **Jarvis Target Files:**
  - New overlay package/classes under `app/src/main/java/com/jarvis/assistant/ui/overlay/` (or alongside `TaskProgressOverlay.kt`)
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt`
- **Joyride Reference:** `SkydiveOverlays.kt`, `SkydivePointer.kt`, `SkydiveInk.kt`, `SkydiveBubble.kt`, `InkMarks.kt`, `CursorIdle.kt`
- **Goals:**
  - [ ] Render an optional visual cursor/pointer that glides to tap coordinates with pulse feedback without delaying gesture execution.
  - [ ] Support temporary on-screen ink drawings (circles, highlights, arrows) and auto-expiring caption bubbles (e.g., guiding the user where to tap).
  - [ ] Use `TYPE_ACCESSIBILITY_OVERLAY` + `FLAG_NOT_TOUCHABLE` + `FLAG_NOT_FOCUSABLE` so overlays never intercept user touches and do not require `SYSTEM_ALERT_WINDOW`.
  - [ ] Automatically clear ink/captions when the active window changes or session ends.
  - [ ] Show a brief non-interactive end/timeout pill after a session terminates.
  - [ ] Respect display cutouts/status bar safe top area and keep high-contrast readable styling.

### [P5] Held-Pointer Drag State Machine
- **Priority:** Medium
- **API Guard:** API 26+ (`GestureDescription.StrokeDescription.continueStroke`)
- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt`
- **Joyride Reference:** `SkydiveGesture.kt`
- **Goals:**
  - [ ] Model continuous drags with explicit `gesture_id` and phases (`down`, `move`, `up`, `cancel`).
  - [ ] Keep only one held pointer active on the main thread; ignore stale/out-of-order IDs.
  - [ ] Skip empty continuations (same `x, y`) to prevent Android from rejecting the stroke.
  - [ ] Enforce a maximum hold-duration expiry timer so a pointer never gets stuck down.
  - [ ] Never retry a failed release as a new tap.

### [P6] Quick Entry Points & Session Controls (QS Tile, Widget, Mic Mute, Session Limit)
- **Priority:** Medium
- **API Guard:** `TileService` (API 24+; `TileServiceCompat.startActivityAndCollapse` for Android 14+ compatibility), `AppWidgetProvider` (API 26+)
- **Jarvis Target Files:**
  - New `StartTile.kt` (`TileService`) and `StartWidget.kt` (`AppWidgetProvider`) + XML metadata
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/jarvis/assistant/background/JarvisConversationService.kt`
- **Joyride Reference:** `StartTile.kt`, `StartWidget.kt`, `SessionMicrophone.kt`, `SessionLimit.kt`
- **Goals:**
  - [ ] Add a Quick Settings tile to start/stop Jarvis voice + screen control directly inside the current app (without jumping to Jarvis home screen).
  - [ ] Add a compact 1×1 home-screen widget to launch a session quickly and reflect active/inactive state.
  - [ ] Add configurable session timeout limit (e.g., 10 / 30 / 60 min) with automatic clean shutdown and end pill notification.
  - [ ] Add live microphone mute/unmute toggle while keeping screen sharing and automation active.

### [P7] Low-Latency Screen Scanning & Live Action Pipeline (Root-Cause Fixes)
- **Priority:** Critical (Top Speed Bottleneck)
- **Goal:** Eliminate delays so Jarvis reacts quickly and starts acting *while the user is speaking*, without requiring a self-managed backend server.
- **Verified Root Causes (Jarvis vs. Joyride Code Audit):**
  1. **Screen Streaming Gap (1 FPS Base64 JPEG vs. 30 FPS Hardware H.264):**
     - `ScreenCaptureManager.kt` (`minFrameIntervalMs = 1000L`, `maxDimension = 768f`, CPU `RGBA_8888` Bitmap copy throttled to 500ms, JPEG `quality = 70`) + `GeminiLiveWebSocket.kt:1061-1074` (`if (now - previous < 1000L) return`).
     - **Bug:** Post-action verification frames share that exact same `1000ms` rate limiter and get silently dropped!
     - Joyride (`SkydiveVideo.kt`, `SkydivePeer.kt`) streams up to 30 FPS hardware H.264 directly from `SurfaceTexture` with `STIME` SEI frame timestamps and zero JPEG/Base64 overhead.
  2. **Blocking Tool Calls, Untuned VAD & Wrong Thinking Flag:**
     - `GeminiLiveWebSocket.kt:210-235`: No `realtime_input_config` (`automaticActivityDetection` / `silenceDurationMs` / `endOfSpeechSensitivity`) — uses slow default server silence wait.
     - No `behavior: "NON_BLOCKING"` on tool declarations — tool execution stalls voice turns.
     - `thinking_budget = 0` is only applied `if (activeModel.contains("2.5"))` (`GeminiLiveWebSocket.kt:230-234`); current default `gemini-3.1-flash-live-preview` uses `thinking_level` (`"minimal"` | `"low"` | `"medium"` | `"high"`), NOT `thinking_budget`!
     - Joyride/Skydive runs full-duplex audio + video + commands in parallel over WebRTC DataChannel.
  3. **Hard-Coded `Thread.sleep()` & `delay()` Waterfall:**
     - `JarvisAccessibilityService.kt` (lines 1884–2453): **11 blocking `Thread.sleep()` calls** (60–300ms each).
     - `VisualTaskOrchestrator.kt`: `delay(280L)` click debounce (line 588), fixed `delay(300-700L)` after actions (lines 750, 829, 845, 882, 1061, 1094, 1289, 1494, 1552, 1590), and `waitForStableUi` (`220ms + 100ms` polling).
     - `ActionVerifier.kt`: extra `delay(80)` loops (up to 3×) and `delay(200)`.
     - Combined overhead: **~0.8–2.0+ seconds wasted per single action.**
     - Joyride (`SkydiveGesture.kt`, `SkydiveCalls.kt`, `SkydivePointer.kt`): **Zero `Thread.sleep()`** — gesture dispatch never waits for animations.
  4. **Extra `inspect_screen()` LLM Round Trips:**
     - Jarvis frequently runs `inspect_screen()` → wait → `click_ui_element()` → verify → `inspect_screen()`, adding 1–2+ seconds per extra LLM turn.
     - Joyride acts directly on coordinates from the latest frame (`frame_id` / `input_video_capture_ntp_ms`).
- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/network/GeminiLiveWebSocket.kt`
  - `app/src/main/java/com/jarvis/assistant/vision/ScreenCaptureManager.kt`
  - `app/src/main/java/com/jarvis/assistant/vision/VisualTaskOrchestrator.kt`
  - `app/src/main/java/com/jarvis/assistant/automation/accessibility/JarvisAccessibilityService.kt`
  - `app/src/main/java/com/jarvis/assistant/automation/agent/ActionVerifier.kt`
- **Action Plan (Zero-Backend First):**
  - [ ] Add `behavior: "NON_BLOCKING"` to Gemini Live function declarations so audio continues flowing during tool execution.
  - [ ] Configure `realtime_input_config.automaticActivityDetection` (higher `endOfSpeechSensitivity`, shorter `silenceDurationMs`) for faster turn/action triggering.
  - [ ] Fix thinking config for `gemini-3.1-flash-live-preview`: send `thinking_level: "minimal"` (instead of `thinking_budget` gated on `"2.5"`).
  - [ ] Replace fixed `Thread.sleep()` / `delay(300-700L)` chains with event-driven `uiChanges` waits (tight timeout cap ~50–120ms) and avoid blocking `sendToolResponse` on slow verification.
  - [ ] Decouple post-action frames from the `1000ms` periodic limiter in `GeminiLiveWebSocket.sendMediaChunk` (priority bypass after actions) and skip duplicate unchanged frames.
  - [ ] Prefer direct visual `(x, y)` coordinates when screen share is active and include a compact UI summary directly inside every action's `sendToolResponse` to eliminate extra `inspect_screen()` round trips.
  - [ ] *(Optional long-term)* Adopt WebRTC transport when migrating to the Live Interactions API (see P8).

### [P8] Gemini Live Model Selection & API Upgrade Path
- **Priority:** High
- **Context:** User is already on a **Pro plan** and wants the best Gemini model for real-time voice + live screen action **without** managing a backend server.
- **Model Comparison:**

| Model | Key Strength | Endpoint / Transport | Fit for Jarvis |
|---|---|---|---|
| **`gemini-live-duplex-1`** | **Full-duplex:** listen, see (1 FPS feed), think, and speak simultaneously on one timeline + native async tool calling & natural barge-in | Live Interactions API (`/v1beta/interactions/live`); **WebRTC recommended** (WebSocket also supported). **Not** supported on legacy `BidiGenerateContent` | **Closest match to Joy / Skydive** — requires upgrading Jarvis networking from `BidiGenerateContent` to Live Interactions API |
| **`gemini-live-1` / `gemini-3.8-live`** | Production real-time audio+video, 70+ languages (strong Kannada support), multi-step + **default `NON_BLOCKING` tool calling** | Live API (WebSocket / WebRTC) | More stable than `3.1-flash-live-preview` (`gemini-3.8-live` is already in `GeminiLiveModels.kt`) |
| **`gemini-3.1-flash-live-preview`** *(Current Default)* | Supports `thinking_level: "minimal"` and `NON_BLOCKING` function calling | Legacy `BidiGenerateContent` WebSocket | Easiest **immediate zero-backend** upgrade once config/latency fixes in P7 are applied |
| **Built-in `computer_use` tool** | Accurate UI grounding/clicking for hard multi-step tasks (`gemini-2.5-computer-use-preview-10-2025` is shut down) | Standard / Interactions API | Helper only for complex non-realtime UI tasks — not for live voice chat |

- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/data/model/GeminiLiveModels.kt`
  - `app/src/main/java/com/jarvis/assistant/network/GeminiLiveWebSocket.kt`
  - *(Stage B)* New Live Interactions API client (WebRTC or WebSocket transport)
- **Two-Stage Rollout Plan:**
  - [ ] **Stage A (Immediate, Zero-Backend):** Stay on `BidiGenerateContent` with `gemini-3.1-flash-live-preview` (or test `gemini-3.8-live`), apply P7 (`thinking_level: "minimal"`, `NON_BLOCKING`, tuned VAD, remove sleeps, priority post-action frames).
  - [ ] **Stage B (True Full-Duplex, Joy/Skydive Feel):** Migrate Jarvis transport from `BidiGenerateContent` to **Live Interactions API (`/v1beta/interactions/live`)** with **`gemini-live-duplex-1`** (direct API key for personal dev/testing on own device; ephemeral token server only if ever shipping publicly). Keep tool calls fast (<20s) to avoid model drift.

### [P9] Auto Mode — Automatic Gemini Model Fallback & Switching
- **Priority:** High (Bundled with Phase 2 alongside P7 & P8)
- **Problem Today:** `GeminiLiveWebSocket.kt:140-146` only has a single hardcoded fallback (`if (activeModel != MODEL_3_8_LIVE) activeModel = MODEL_3_8_LIVE`) on setup rejection — it doesn't cycle through an ordered list of supported models or handle unsupported/quota/404 cases cleanly.
- **Jarvis Target Files:**
  - `app/src/main/java/com/jarvis/assistant/data/model/GeminiLiveModels.kt`
  - `app/src/main/java/com/jarvis/assistant/network/GeminiLiveWebSocket.kt`
  - `app/src/main/java/com/jarvis/assistant/data/preferences/AppPreferences.kt`
  - Settings UI (`ApiConnectionActivity.kt` / `SettingsFragment.kt`)
- **Goals:**
  - [ ] Add an **Auto Mode** option (default ON) alongside manual model selection in Settings.
  - [ ] Maintain an ordered fallback chain of verified live models for the active transport (e.g., on `BidiGenerateContent`: `gemini-3.1-flash-live-preview` ↔ `gemini-3.8-live` ↔ other supported Live IDs; once Stage B lands: prefer `gemini-live-duplex-1` on Live Interactions API first, then fall back to `BidiGenerateContent` models).
  - [ ] Trigger automatic switch on:
    - Model unsupported / rejected during `setup`
    - HTTP `404` / deprecated model / access denied for that specific model
    - Repeated `429` / `RESOURCE_EXHAUSTED` quota errors on a single model (with cooldown before retrying it)
  - [ ] Do **not** switch models on invalid API key (`API_KEY_INVALID` / `401` / bad key) — report that clearly to the user.
  - [ ] Track tried models per session to prevent infinite switching loops; stop with a clear error message if every model fails.
  - [ ] Remember the last working model and show the active model live in the UI/status badge (e.g., `Auto • gemini-3.8-live`).

---

## 3. Explicitly Out of Scope (Do NOT Adopt from Joyride)
- **OpenAI Skydive auth & WebRTC signaling** (`ChatLogin.kt`, `ChatCredentials.kt`, `SkydiveSignaling.java`, `SkydivePeer.kt`) — Jarvis stays on Gemini Live (not ChatGPT).
- **30 FPS H.264 + STIME SEI frame embedding** — tied to Skydive WebRTC backend; unnecessary while on Gemini Live's ~1 FPS video frame stream.
- **Self-managed backend server / CLI commands** — avoided per user preference; prioritize direct Android client changes.
- **Dropping Android 8–11 support** — Joyride targets Android 12+; Jarvis must preserve `minSdk 26` with proper `Build.VERSION.SDK_INT` guards.
- **Deprecated preview models** — do not use shut-down `gemini-2.5-computer-use-preview-10-2025`.

---

## 4. Suggested Implementation Phases

1. **Phase 1 — Priority #1 (Bugs & Stability First):** `[P0]` Full codebase bug/problem audit & fix (build health, networking, voice, accessibility, UI/permissions).
2. **Phase 2 — Priority #2 (Response Speed + Auto Mode):** `[P7]` Low-latency screen scanning & live action pipeline (VAD tuning, `NON_BLOCKING` tools, `thinking_level: "minimal"`, remove `Thread.sleep()` / fixed `delay()`, post-action frame bypass, drop extra `inspect_screen()` calls) + `[P8]` Stage A + `[P9]` Auto Mode Gemini model fallback.
3. **Phase 3 — Safety & Reliability Foundation:** `[P3]` Sensitive-field & system dialog guardrails + `[P2]` Generation fencing & user-interrupt.
4. **Phase 4 — Better Automation Controls:** `[P1]` No-clipboard IME typing + legacy fallback + `[P5]` Held-pointer drag state machine.
5. **Phase 5 — Visual Guidance & UX Polish:** `[P4]` `TYPE_ACCESSIBILITY_OVERLAY` pointer, ink, captions, end pill + `[P6]` QS tile, widget, mic mute, session limit.
6. **Phase 6 — Next-Gen Full-Duplex Upgrade (Optional):** `[P8]` Stage B (Live Interactions API `/v1beta/interactions/live` + `gemini-live-duplex-1` WebRTC/WebSocket).

---

## 5. Additional Items & Implementation Status (2026-12-31)

### Completed in Source Code (Static Checks Pending Compile in Android Studio / SDK)
- **ECC Plugin Installed (for Agent, not Jarvis):** Native Antigravity plugin installed at `~/.gemini/config/plugins/ecc/` (`v2.2.3`, MIT, zero npm deps) with 10 focused Android/Kotlin/TDD/Security/Audit skills, Kotlin+Common rules, and 4 adapted review/optimization agents.
- **`[P0]` Gradle Build Config Fixed:** Removed conflicting root `repositories {}` (`FAIL_ON_PROJECT_REPOS`), removed incompatible Compose `1.5.14` compiler under Kotlin `2.0.20`, and removed unused Hilt plugin/dependencies in `build.gradle.kts` & `app/build.gradle.kts`.
- **`[P1]` No-Clipboard IME Typing:** Added `JarvisImeEditor.kt` (`commitText()` on API 33+, safe `ACTION_SET_TEXT`/focus fallback on API 26–32), added `flagInputMethodEditor` to `accessibility_service_config.xml`, wired `onCreateInputMethod()` & no-clipboard-first path into `JarvisAccessibilityService.kt`.
- **`[P2]` Generation Fencing & User-Interrupt:** Added `interactionGeneration` epoch tracking in `JarvisAccessibilityService.kt`, invalidating on `TYPE_TOUCH_INTERACTION_START`, window switch, rotation/config change, IME changes, and unbind.
- **`[P3]` Safety Guardrails:** Added `AccessibilityGuardrails.kt` (`isPassword`, `isAccessibilityDataSensitive` API 34+, `PermissionController` & `PackageInstaller` blocklist, SystemUI panel-only allowlist, screen-lock check) and wired into click/type paths.
- **`[P4]` Non-Touchable Overlay:** Added `JarvisPointerOverlay.kt` (`TYPE_ACCESSIBILITY_OVERLAY` + `FLAG_NOT_TOUCHABLE` pointer, tap pulse, ink highlights/strokes, captions, session-end pill).
- **`[P5]` Held-Pointer Drag State Machine:** Added `JarvisGestureController.kt` (`gesture_id`, `down`/`move`/`up`/`cancel`, 10s hold expiry timer, empty-continuation guard).
- **`[P6]` Quick Entry Points & Session Limit:** Added `JarvisQuickTile.kt`, `JarvisStartWidget.kt`, widget XML/layout, registered in `AndroidManifest.xml`, and wired `sessionTimeoutMinutes` into `JarvisConversationService.kt`.
- **`[P7]` 15–30 FPS Local Capture & Low-Latency Pipeline:**
  - Upgraded `ScreenCaptureManager.kt` to **15 FPS default (configurable 1–30 FPS)** local double-buffered capture with reusable buffers, `measuredCaptureFps`, 8×8 change detection, and `triggerImmediateSnapshot()`.
  - Upgraded `GeminiLiveWebSocket.kt` with `thinking_level: "minimal"` (3.x) / `thinking_budget: 0` (2.5), tuned `realtime_input_config.automatic_activity_detection`, `behavior: "NON_BLOCKING"` tool declarations (with compatibility auto-retry stripping), and `forceImmediate` priority frame bypass.
  - Replaced `280ms` click debounce & fixed `300–700ms` delays in `VisualTaskOrchestrator.kt` and `ActionVerifier.kt` with event-driven `waitForUiPulse()` (and tightened `smartTypeText` waits).
- **`[P9]` Auto Mode Model Fallback:** Implemented ordered `AUTO_FALLBACK_CHAIN` switching in `GeminiLiveWebSocket.kt` (setup rejection, `404`/unsupported, `429`/quota with 60s cooldown; never switches on invalid API key), fixed `status.startsWith("LIVE")` bug in `JarvisConversationService.kt`, and persisted `lastWorkingModel`.

### Remaining / Needs Build Environment
- **Full APK Compile & On-Device Test:** Termux environment currently has no `java`/`ANDROID_HOME`; run `./gradlew :app:assembleDebug` in Android Studio or once SDK/JDK is available.
- **Note on 15–30 FPS vs. Gemini Live Transport Limit:** Local screen capture & change detection now run at **15–30 FPS**; however, Google's `BidiGenerateContent` WebSocket caps continuous video uploads near ~1 FPS. For full 15–30 FPS streaming, migrate to **Stage B (`gemini-live-duplex-1` on Live Interactions API / WebRTC)**.
- **Optional UI Polish:** Add toggles/selectors in Settings UI for Auto Mode, Target FPS (1–30), Session Timeout, and Visual Guidance Overlay (preferences keys are already wired in `AppPreferences.kt`).

_Ready for additional items from user._
