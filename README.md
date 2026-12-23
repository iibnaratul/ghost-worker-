# GHOST//WORKER

**YOUR DEVICE. YOUR DATA. YOUR AGENT.**

A local-first, strictly offline, Jarvis-style AI file agent for Android — built with Kotlin, Jetpack Compose, Room, WorkManager, Android Storage Access Framework (SAF), and an ARM64 `llama.cpp` JNI runtime running a GGUF model entirely on-device.

> **Status (23 Dec 2026):** Real token generation, chat, memory, voice, and a real file-organise action are **proven on a Nothing Phone 3a**. See [Verification](#verification--what-is-actually-proven) for exactly what is proven, built-but-unverified, and still planned. This README does not claim unverified features as working.

---

## What it does

Talk or type in English, Bangla, or Banglish. GHOST//WORKER routes each request honestly:

- **Chat** — local GGUF LLM (Qwen2.5-1.5B-Instruct Q4_K_M), streaming replies, Bangla/Banglish/English.
- **Memory** — remembers owner facts (name, preferences) with source + date; recall is deterministic, never invented.
- **Deterministic commands** — battery, storage, torch, alarm, reminders, help/capability answers from a real registry.
- **File actions with approval** — organise files by type or by language, duplicate detection, tidy proposals. Every consequential action follows **PLAN → APPROVAL → EXECUTE → VERIFY → RECEIPT → UNDO**. No receipt, no "done" claim — an action-claim guard blocks chat replies that promise actions no tool executed.
- **Voice** — text-to-speech replies + push-to-talk speech input, natural male Jarvis voice profile (see [Voice](#voice)).
- **Self-improvement** — skill proposals with diff → test → owner approval → rollback. Core code changes only via patch proposal + CI + owner-approved install. It never silently rewrites itself.
- **Daily brief + curiosity** — local brief (battery, storage, pending ops) and occasional questions to learn the owner, always skippable.
- **Terminal sandbox** — allow-list commands with approval queue and logs. No root claims.

Pipeline for every task:

```
PERCEIVE → UNDERSTAND → PLAN → VERIFY → EXECUTE → REMEMBER
```

## Privacy & safety

- **Zero cloud AI, zero `INTERNET` permission, no Firebase, no telemetry.** The model runs on the phone; files never leave the device.
- **Guardian model (L0–L4):** READ → ANALYZE → PROPOSE → APPROVED EXEC → RESTRICTED (extra confirmation for destructive deletes).
- **Truth labels everywhere:** `VERIFIED`, `MEMORY`, `INFERENCE`, `DON'T KNOW`, plus route chips (`CHAT`, `ACTION_PLAN`, `RECEIPT`, `CAPABILITY`). Engine that produced an answer is always shown (`LOCAL GGUF`, `DETERMINISTIC`, `EXTRACTIVE FALLBACK`).
- **No mock output:** if the native library or model is missing, the app says so plainly (English + Bangla) and deterministic features keep working.
- **No silent overwrites/deletes.** Duplicate deletion is blocked for overlapping-folder mirror entries; true duplicates show exact paths/sizes before approval.
- Document text is quarantined as untrusted data to resist prompt injection.

## Storage access

Two modes, both honest about Android limits:

1. **Multi-root SAF** (`OpenDocumentTree`) — authorize folders (e.g. `snaptube`, `snaptube audio`); subfolder grants are recognised for tasks inside them, permissions persist across restarts, overlapping roots are detected and indexed once.
2. **Optional All Files Access** (`MANAGE_EXTERNAL_STORAGE`, ZArchiver model) for personal/sideloaded builds — native browsing of shared storage, MediaStore pass, incremental scanning with SHA-256 duplicate detection.

> **Play policy:** `MANAGE_EXTERNAL_STORAGE` is restricted on Google Play to file-manager-category apps. For Play distribution, remove it and rely on SAF.
>
> **Android restriction:** `Android/data` and `Android/obb` stay blocked by the OS even with All Files Access; the app labels them `RESTRICTED` instead of pretending.

## Model setup

| Item | Value |
|---|---|
| Model | Qwen2.5-1.5B-Instruct, GGUF Q4_K_M (~940 MB on device) |
| Official source | `https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF` (`qwen2.5-1.5b-instruct-q4_k_m.gguf`) |
| Runtime | `llama.cpp` **v1.2.0** (pinned — do not chase `master`), ARM64-v8a JNI |
| Build flags | `GGML_NATIVE=OFF`, `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod`, CPU-only (no OpenCL/Vulkan/BLAS/OpenMP) |
| **Proven config** | `flash_attn=AUTO`, `batch/ubatch=16/16`, `threads=4`, `ctx=1024`, KV f16/f16, mmap |
| Measured on Nothing Phone 3a | RAW completion **10.5 tok/s** (TTFT 180 ms), chat smoke "2 + 2 equals 4" (TTFT 929 ms), Bangla generation 7.1 tok/s |

Import the `.gguf` in **Config → Model Setup**; the app verifies GGUF header, tensors, and SHA-256, and shows live diagnostics (LIB PRESENT → LIB LOADED → MODEL FILE → IN RAM → FIRST TOKEN → COMPLETED). A/B toggles (flash attention, batch/ubatch, threads, ctx) allow on-device comparison without rebuild; proven defaults above ship as default.

Native safeguards: ChatML template from GGUF metadata, EOS/`<|im_end|>` stop handling, UTF-8-safe token streaming (Bangla/emoji safe), greedy sampling at temperature 0, repeat penalty for chat, cancel + 30 s first-token / 15 s stall watchdogs, fail-fast compute-error latch (code `-13`, aborts <1 s instead of hanging), automatic KV-clear + reload + one retry on compute failure.

## Voice

- **Speak:** sentence-chunked TTS while tokens still stream; STOP/interrupt; speaks only reply text (never chips/labels/stats); DND/silent respected; short spoken-style replies when voice is ON.
- **Jarvis voice profile:** natural **male** voice preferred (en-GB), pitch 0.85, rate 0.95, audition screen grouped by language/gender/quality with LIKE/ROBOTIC owner verdicts and reset-to-default. The default female system voice was tested by the owner and rejected as robotic — it is no longer the default.
- **Bangla:** Bangla script is never read with English phonemes; mixed Bangla/English is split by script. Offline neural male voice (sherpa-onnx/Piper-class) is the planned upgrade, owner-approved download with size shown first — **not yet installed/proven**.
- **Listen:** push-to-talk STT with honest `ON-DEVICE` / `UNAVAILABLE` badge (device-dependent), English/বাংলা locale, partial transcript, same router + Guardian gates. No always-listening by default; wake word is optional/planned with battery cost shown.

## Verification — what is actually proven

### ✅ Proven on device (Nothing Phone 3a, owner screenshots/video, 23 Dec 2026)

- On-device token generation (RAW + CHAT + Bangla) with measured TTFT/tok/s above.
- Chat routing: greetings/questions → LLM chat; explicit commands → deterministic; memory save/recall with source/date; model-not-loaded honest CTA.
- **First real file action completed end-to-end:** songs in `snaptube/snaptube audio` organised into **Bangla / English / Hindi / Unknown** folders; owner checked the folders — all correct; receipt correctly reported 0 unsorted songs left.
- SAF authorization with persisted read/write; overlapping roots detected and indexed once (index corrected from 1000 double-counted to 575 unique files).
- Action-claim guard blocked false "I will organize…" chat claims; clarify/authorize cards honest ("No files were moved").
- Notification dispatch; daily brief with real battery/storage; duplicate scan with SHA-256.

### 🟡 Built, awaiting on-device verification (latest build, 60/60 unit tests)

- Pending-action escape routes (greeting/identity/battery no longer hijacked), slot matching from authorized registry, auto-resume after authorization.
- Compute-graph (`-13`) automatic recovery + warm/cold status chip + config badge + one-tap reload.
- Natural male voice defaults + audition verdicts; duplicate true-path display; completed-op receipts in LOG.
- This README.

### 🔴 Planned / not yet

- Offline neural male voice pack (Piper/sherpa-onnx) + Bangla neural voice evaluation.
- Wake word (optional, battery cost), richer skills, Play-Store SAF-only variant.

## Problems found in testing — and fixed

| Problem (owner evidence) | Root cause | Fix |
|---|---|---|
| Model loaded but no tokens generated | Prefill graph compute failure + 30 s hang | Pinned llama.cpp v1.2.0, safe ARM flags, fail-fast `-13` latch, A/B config; generation proven 10.5 tok/s |
| "hi" routed to search planner | Router order wrong | Confidence-ordered routing; greetings/smalltalk → chat |
| "separate all music" → chat promised, nothing moved | No action grounding | PLAN→APPROVAL→EXECUTE→VERIFY→RECEIPT→UNDO + action-claim guard |
| Authorized `snaptube` but app demanded Downloads root | Registry matched display name only | Subtree grants recognised by document ID/path; persisted-permission verification |
| Follow-ups ("yes/go/scan") → chat false promises | No pending-action state | Persisted PendingAction state machine; follow-ups route to the task |
| 500 "duplicate" clusters / 1.1 GB reclaimable | Overlapping roots double-indexed same songs | Canonical file identity, index once, mirror entries never deletable |
| Pending action hijacked "hello/who am I" | Pending priority too broad | Escape routes for greeting/identity/memory/deterministic; parked resume chip |
| Clarify loop on folder name | Slot not matched to registry | Slot filling from authorized folders; skip clarify when already indexed |
| Chat compute failure dead-end (`-13`) | Stale KV/config drift | Auto KV-clear + proven-config reload + one retry + RELOAD button |
| Female robotic TTS voice | System default voice | Male Jarvis profile (pitch 0.85, rate 0.95), audition + verdicts, neural voice planned |
| Model repeatedly unloaded | Lifecycle/memory pressure | Keep-loaded default, warm status chip, auto-reload with progress |

## Build & CI

- Android app: Kotlin + Jetpack Compose, Material 3, Room, DataStore, WorkManager.
- Native `libghost_llama.so` builds in GitHub Actions (`.github/workflows/android.yml`): JDK 17, Android NDK, CMake, pinned `llama.cpp` v1.2.0; CI unzips the APK and fails loudly if `lib/arm64-v8a/libghost_llama.so` is absent. Artifact: `ghostworker-arm64-debug-apk`.
- Unit/Robolectric tests: `./gradlew :app:testDebugUnitTest` (latest: **60/60 passing**).
- Builder workspaces may have no git remote/NDK: sync via Export ZIP or GitHub sync to `iibnaratul/ghost-worker-` to trigger CI, then install the APK on device. **Built ≠ pushed ≠ installed** — each state is reported separately.

## Permissions

| Permission | Why | When |
|---|---|---|
| SAF folder grants | Read/write only folders owner picks | On authorize tap |
| `MANAGE_EXTERNAL_STORAGE` (optional) | ZArchiver-style all-files browsing, personal build | Owner enables in system settings |
| `RECORD_AUDIO` | Push-to-talk voice input | First mic tap, with explanation |
| `POST_NOTIFICATIONS` | "Notify me when done" receipts | When owner asks for notification |
| Torch / alarm / reminders | Deterministic commands | On command |

No `INTERNET` permission. No accounts. No analytics.

## Known limitations

- `Android/data` / `Android/obb` restricted by Android OS.
- Play Store: remove `MANAGE_EXTERNAL_STORAGE` for store builds (SAF-only).
- Background work limited by Doze/App Standby; WorkManager minimum 15 min periodic.
- Permanent deletion cannot be rolled back; moves/renames/created folders support undo where the provider permits.
- PDF extraction: pure-Kotlin (uncompressed + FlateDecode); scanned/image PDFs flagged `SCANNED_OR_EMPTY`.
- STT on-device availability depends on the phone's speech services; labelled honestly.
- 1.5B model: fast and private, but not a frontier LLM — truth labels and deterministic tools exist so it never has to bluff.

## Roadmap

1. Offline neural male Jarvis voice + Bangla voice evaluation (owner ear decides).
2. More approval-gated skills (document organise, photo sort, backup/restore).
3. Optional wake word with measured battery cost.
4. SAF-only Play variant.

## Credits & licenses

- `llama.cpp` / `ggml` — MIT.
- Qwen2.5-1.5B-Instruct GGUF — see model card license on Hugging Face.
- Piper / sherpa-onnx (planned voice) — see respective licenses when integrated.

---

*README updated 23 Dec 2026 to match on-device reality: generation, chat, memory, SAF organise-by-language, and notifications proven; latest routing/voice/recovery build awaiting install verification; neural voice planned, not claimed.*
