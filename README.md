# GHOST//WORKER

**YOUR DEVICE. YOUR DATA. YOUR AGENT.**

Local-first, strictly offline native Android autonomous file-intelligence and automation agent built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager, Android Storage Access Framework (SAF), optional All Files Access (`MANAGE_EXTERNAL_STORAGE`), and an ARM64-v8a `llama.cpp` JNI runtime.

---

## Core Architecture & Philosophy

Every task follows the deterministic pipeline:

```
PERCEIVE → UNDERSTAND → PLAN → VERIFY → EXECUTE → REMEMBER
```

- **Zero Cloud AI APIs** — no network calls, no `INTERNET` permission in `AndroidManifest.xml`, no Firebase.
- **No Mock LLM Output** — if `libghost_llama.so` or a `.gguf` model is missing, the app reports the real runtime state honestly in **English + Bangla** while all deterministic engines remain fully operational.
- **Engine Labeling** — summaries, Q&A answers, and command plans explicitly display whether `LOCAL GGUF`, `EXTRACTIVE FALLBACK`, or `DETERMINISTIC PLANNER` produced the result.
- **Guardian Security Model (L0–L4)** — Level 0 READ, Level 1 ANALYZE, Level 2 PROPOSE, Level 3 APPROVED EXEC, Level 4 RESTRICTED (explicit extra confirmation for destructive deletes). Zero silent overwrites; rollback supported where technically possible (rename, mkdir, report write). Document text is quarantined inside untrusted-data boundaries to resist prompt injection.

---

## Full Storage Access (ZArchiver Model) & Multi-Root SAF

GHOST//WORKER supports two storage access modes:

1. **All Files Access (`MANAGE_EXTERNAL_STORAGE`)** — opens Android's system toggle (`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`) with a Bangla/English explanation. When granted, unlocks native `java.io.File` browsing of shared storage with breadcrumbs, bounded folder sizes, sort (`NAME`, `SIZE`, `DATE`, `TYPE`), `.nomedia` display hints, incremental scanning (skips SHA-256 re-hashing unchanged files), live progress + cancel, and a fast `MediaStore` pass deduplicated by canonical URI.
2. **Multi-Root SAF Fallback (`OpenDocumentTree`)** — add, list, scan, and remove multiple user-granted SAF folders at any time.

> **Google Play Policy Notice:** `MANAGE_EXTERNAL_STORAGE` is restricted on Google Play to core file-manager-category apps. This project is configured as a personal / sideloaded build. For Play Store distribution, remove `MANAGE_EXTERNAL_STORAGE` and rely on the multi-root SAF flow.

> **Android 11+ System Restriction:** Even with All Files Access granted, Android blocks direct access to `Android/data` and `Android/obb`. GHOST//WORKER detects and skips these paths and labels them honestly as `RESTRICTED`.

---

## Native Build & Generation Hang Fixes (`.github/workflows/android.yml`)

Native `libghost_llama.so` builds run in GitHub Actions CI (`JDK 21`, Android SDK, NDK `26.3.11579264`, CMake `3.22.1`, shallow-cloned `ggml-org/llama.cpp`) using `-PGHOST_BUILD_NATIVE=true -PLLAMA_CPP_DIR=/path/to/llama.cpp`. CI unzips `app-debug.apk`, lists `lib/arm64-v8a/*`, and fails loudly if `libghost_llama.so` is absent.

Key `llama.cpp` JNI fixes included:
- **Chat template:** Applies the GGUF model's embedded `tokenizer.chat_template` via `llama_model_chat_template` / `llama_chat_apply_template` (fallback: built-in `"chatml"` then inline ChatML `<|im_start|>...<|im_end|>`) and avoids double-BOS tokens.
- **Stop tokens / EOS:** Stops on `llama_vocab_is_eog` and `<|im_end|>`, `<|endoftext|>`, `<|eot_id|>`, `<|end|>`, and `</s>` with suffix holdback.
- **Greedy sampling:** Uses `llama_sampler_init_greedy()` when `temperature <= 0.001f` (fixes stall/undefined behavior at `temp = 0.0`).
- **Cancellation & watchdog:** Installs `llama_set_abort_callback` so cancel interrupts prefill immediately, polls native atomic phase/token/elapsed/TTFT telemetry every 250 ms, and enforces a 30-second TTFT timeout watchdog surfacing the native log tail.
- **Opaque session IDs:** Avoids ARM64 Scudo `0xB4` tagged-pointer negative-handle failures by mapping sessions to positive integer IDs (`>= 1L`).

---

## Known Limitations

1. **Android/data & Android/obb:** Restricted by Android OS even with `MANAGE_EXTERNAL_STORAGE`.
2. **Play Store policy:** `MANAGE_EXTERNAL_STORAGE` requires Play review approval as a file manager; keep SAF-only for standard store builds.
3. **Background monitoring:** Android Doze / App Standby limits background polling; WorkManager enforces a 15-minute minimum periodic interval with progress notifications and interrupted-scan recovery.
4. **Deletion rollback:** Permanent filesystem / SAF deletion cannot be rolled back; renames, created folders, and written reports support rollback.
5. **PDF extraction:** Pure-Kotlin extractor handles uncompressed and `FlateDecode` streams and detects `/Encrypt` PDFs; scanned image-only PDFs are flagged as `SCANNED_OR_EMPTY`.
6. **Hardware verification:** Real-device `tokens/sec`, TTFT, and full-storage scan timings on **Nothing Phone 3a** cannot be measured in this cloud build environment.

---

## Verification Status

- Local JVM + Robolectric tests: run via `./gradlew :app:testDebugUnitTest`
- Native `arm64-v8a` APK (`libghost_llama.so`): compiles in `.github/workflows/android.yml` after pushing to GitHub (no NDK/CMake in this container)
- Nothing Phone 3a on-device streaming smoke test (`tok/s` + `TTFT`) & full-storage scan: **pending post-CI device test**
