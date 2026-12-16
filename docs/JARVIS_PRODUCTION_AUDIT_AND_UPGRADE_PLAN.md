# JARVIS Production Audit and Upgrade Plan

**Audit branch:** `audit/security-hardening`  
**Baseline:** `main` at `de862b5b1e7375a835ce21bcd8f2a9bfa22edcbf`  
**Audit date:** 2026-12-16  
**Status:** Static source review in progress; CI validation required before merge. Latest additions include multi-agent orchestration primitives, memory JSON export/clear controls, credential exclusion tests, and lint-report artifact capture.

## 1. Scope and evidence

The repository inventory contains 429 Git tree entries, 340 files, 81 Kotlin/Java source files (approximately 1.18 MB), and one Android unit-test source file on the baseline tree. The existing successful Actions run built a Debug APK only. It did not prove release signing, device behavior, security correctness, or broad test coverage.

This document distinguishes:
- **Confirmed:** directly observed in source/workflow.
- **Mitigated in this branch:** code/workflow change made; must pass CI and review.
- **Open:** needs further implementation or device/API validation.

This is not a claim that every source line has been manually reviewed or that every feature below is already implemented.

## 2. Confirmed findings and remediation

| Severity | Finding | Evidence | Branch action / required action |
|---|---|---|---|
| Critical | OTP values were written to Logcat and extracted from all notification sources, including a generic digit fallback. | `JarvisAccessibilityService.kt` notification handler | Removed plaintext OTP logging; removed generic numeric fallback; extraction is disabled by default pending an explicit user-facing opt-in control. |
| High | Legacy API key could be deleted when EncryptedSharedPreferences initialization failed. | `AppPreferences.kt#migrateApiKeyToEncryptedStorage` | Preserve the legacy value if secure storage is unavailable; remove it only after successful encrypted migration. |
| High | OTA updater treated every release as newer. | `AppUpdateManager.kt` | Added semantic version comparison and a unit-test suite for newer/equal/older/unparseable tags. |
| Critical | Debug APK was published as the rolling production OTA release. | `.github/workflows/build-debug.yml` | Removed Debug-to-OTA publishing. Debug workflow now runs unit tests, lint, and builds a test artifact. Added a separate version-tagged signed Release workflow. |
| High | OTA download had no independent artifact checksum verification. | `AppUpdateManager.kt` | Updater now requires `app-release.apk` plus `app-release.apk.sha256` and verifies SHA-256 before opening Android Package Installer. |
| High | Gemini Live API key is included in the WebSocket URL query string. | `GeminiLiveWebSocket.kt` | Open: verify the currently supported Gemini Live authentication flow before changing it. Do not switch to an Authorization header without API confirmation. Ensure request URLs are never logged. |
| High | Runtime tamper verification previously checked only package name; an unused signature check contained a placeholder fingerprint and a stale repository URL. | `SecurityManager.kt`, `AppIdentityVerifier.kt` | This branch uses the configured pinned release certificate verifier during app startup and corrects the official repository URL. Physical release-install testing is still required. |
| High | Accessibility service requests broad event/window/screenshot capabilities. | Manifest and accessibility service XML | Open: implement per-capability controls, clear just-in-time disclosure, sensitive-app exclusions, visible pause/kill switch, and data minimization. |
| High | Memory and conversation services logged saved facts, user speech, assistant text, and recognized commands; memory learning also lacked a credential exclusion gate. | `MemoryManager.kt`, `JarvisConversationService.kt` | This branch redacts personal fact values and raw conversation/command text from Logcat, blocks password/PIN/OTP/API-key/payment-credential-like content from long-term memory, and adds regression tests. Open: review remaining exception diagnostics and add retention/user controls. |
| Medium | Agent action verification can treat any UI change as insufficient without checking the requested postcondition. | `ActionVerifier.kt` | Open: verify expected destination/state and add deterministic tests for success, failure, timeout, and ambiguous transitions. |
| Medium | Prompt construction is concentrated in a very large generator and includes fixed identity/default assumptions. | `PromptGenerator.kt` | Open: split system policy, persona, tool instructions, user preferences, and task context into independently testable prompt modules. |
| Medium | Existing audit documents may describe an older repository state. | Existing audit/test markdown files versus current manifest/source | Open: regenerate reports from the current commit and attach reproducible test evidence. |
| Medium | Unit-test coverage is extremely small relative to the source tree. | Baseline tree: one Android unit-test file | CI now runs unit tests and lint; expand coverage by module before declaring production readiness. |

## 3. Changes made in this branch

Additional audit correction:
- Removed the hard-coded `Tadipaar` fallback that caused JARVIS to claim an unsaved favorite song as a known user preference.
- Corrected the stale `zoya-ai-356/Jarvis` repository URL in developer identity metadata.
- Added regression tests to ensure an absent favorite song is never invented.


1. Stop writing OTP values to Logcat and stop extracting arbitrary numeric strings.
2. Disable notification OTP collection by default until an explicit privacy control is implemented.
3. Preserve the legacy API key if encrypted storage cannot be initialized.
4. Offer OTA updates only when a strictly newer semantic version exists.
5. Reject Debug APKs as OTA packages.
6. Require a signed Release APK and a SHA-256 sidecar before install.
7. Verify downloaded APK SHA-256 before launching Package Installer.
8. Restrict both APK and checksum downloads to exact official GitHub release asset URLs, with regression tests.
8. Debug CI runs `testDebugUnitTest`, `lintDebug`, and `assembleDebug`.
9. Production releases are built only from version tags (`v*`) and require keystore/signing secrets.
10. Add tests for semantic version comparison.
11. Redact personal memory values from Logcat.\n12. Redact raw user speech, assistant output, and command text from conversation-service logs.\n13. Add user-controlled JSON export and clear-all controls to the memory screen.\n14. Add a dependency-aware multi-agent orchestration core with explicit approval and failure gates, plus unit tests.\n15. Add a long-term-memory credential exclusion guard and regression tests.

## 4. Release setup required

The signed Release workflow expects these GitHub Actions secrets:
- `JARVIS_RELEASE_KEYSTORE_BASE64`
- `JARVIS_RELEASE_STORE_PASSWORD`
- `JARVIS_RELEASE_KEY_ALIAS`
- `JARVIS_RELEASE_KEY_PASSWORD`
- `JARVIS_RELEASE_CERT_SHA256`

Optional repository variables:
- `JARVIS_DEVELOPER_NAME`
- `JARVIS_COPYRIGHT_OWNER`

The release keystore must be the same signing identity used for the installed production app. Do not generate a new key if existing users must receive in-place updates. Never commit the keystore or passwords.

To publish a release after configuring secrets, push a version tag such as `v1.8.8`. The workflow creates a signed `app-release.apk` and its checksum. Without the signing secrets, a production APK cannot be safely generated by CI.

## 5. Feature expansion plan

The feature ideas below are tracked as product work. They are not represented as completed features merely because they appear in this plan.

| Feature | Priority | Delivery scope / acceptance criteria |
|---|---|---|
| Multi-agent intelligence | P1 | **Core implemented in this branch:** typed agent roles, dependency-validated task graph, sequential delegation through an `AgentWorker` adapter, dependency result sharing, failure propagation, user approval gate, and execution records. Remaining: connect real model/provider adapters, persist runs, add UI, and parallel execution with resource limits. |
| Computer-use agent | P1 | Screenshot grounding, UI element targeting, action allowlist, user confirmation for sensitive actions, rollback/stop control, postcondition verification. |
| Advanced memory | P1 | **Partially implemented in this branch:** user-triggered JSON export and explicit clear-all control added to Memory screen; existing review/edit/delete-one remains. Remaining: source/confidence metadata, semantic retrieval, retention expiry, encryption at rest for database facts, and sensitive-data exclusions. |
| Hybrid offline AI | P2 | Local lightweight model/commands, online model fallback, explicit routing, offline status, bounded local resource use. |
| Automation Studio | P1 | Visual workflows, triggers, conditions, actions, variables, dry-run, permission checks, execution history, pause/resume. |
| Security Center | P1 | Permission inventory, active-access indicator, privacy events, per-feature toggles, sensitive-app exclusions, emergency stop. |
| Plugin marketplace | P2 | Signed manifests, capability declarations, permission prompts, sandbox boundaries, version pinning, revocation, compatibility checks. |
| Agent Meeting Hall | P2 | Scheduled/ad-hoc multi-agent sessions, transcript, decisions, unresolved questions, action owners, user escalation. |
| Long-term goals | P2 | Goal decomposition, milestones, progress evidence, reminders, user approval before consequential actions. |
| Browser agent | P2 | Domain allowlist, safe browsing, page grounding, form preview, confirmation before submission/payment, downloadable evidence. |
| Smart notification agent | P2 | User-selected apps/categories, local filtering, privacy controls, summaries, no silent response or OTP extraction without opt-in. |
| Knowledge base | P2 | Import documents/URLs, chunking, source citations, local index, deletion propagation, retrieval evaluation. |
| Multilingual voice | P2 | Language selection/detection, speech-to-text/text-to-speech, interruption handling, voice selection, fallback behavior. |
| Device health monitor | P3 | Battery, thermal, memory, storage, network and service health; rate-limited notifications; no unnecessary background polling. |
| Automation recovery | P1 | Retry budgets, checkpoints, idempotency, duplicate-action protection, recovery plans, failure explanations, safe stop. |

## 6. Mandatory test matrix before production

- Unit tests: version parsing, memory retention/deletion, permission gating, action verification, retry policy, command parsing, contact resolution.
- Instrumentation: first launch, permission denial/regrant, process death, boot behavior, notification access, screen capture, foreground-service lifecycle.
- Device tests: Android 13/14/15+ where supported, small-screen Redmi-class device, battery saver, network loss, API timeout, rotation and background/foreground transitions.
- Security tests: no secrets/OTP/transcripts in logs, API-key migration failure, invalid checksum, tampered APK, wrong signing identity, untrusted URL rejection.
- Release tests: signed APK, package ID/version, signing certificate fingerprint, checksum, upgrade over existing install, rollback/recovery policy.
- Automation tests: explicit confirmation, wrong target, duplicate target, stale screen, ambiguous UI, cancellation, timeout, sensitive app exclusions.

## 7. Production readiness gates

Do not mark JARVIS production-ready until:
1. CI tests and lint pass on the final commit.
2. Release signing secrets are configured and the certificate matches the existing installed app.
3. A signed Release APK is produced and checksum verified.
4. Upgrade installation is tested on a physical Android device.
5. Critical security findings are closed and the remaining permissions are justified in the privacy UX.
6. The high-priority feature modules have implementation, tests, and user-facing controls.
