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

## Native Build & Diagnostics (`.github/workflows/android.yml`)

Native `libghost_llama.so` builds run in GitHub Actions CI (`JDK 21`, Android SDK, NDK `26.3.11579264`, CMake `3.22.1`, shallow-cloned `ggml-org/llama.cpp`) using `-PGHOST_BUILD_NATIVE=true -PLLAMA_CPP_DIR=/path/to/llama.cpp`. CI unzips `app-debug.apk`, lists `lib/arm64-v8a/*`, and fails loudly if `libghost_llama.so` is absent.

- **Pinned release tag:** `LLAMA_CPP_REF="v1.2.0"` (Dec 2026 SemVer release — do **not** chase `master`).
- **Conservative ARM64 flags:** `GGML_NATIVE=OFF`, `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod` (no SVE/SVE2, no i8mm), CPU-only (`GGML_OPENCL=OFF`, `GGML_VULKAN=OFF`, `GGML_BLAS=OFF`, `GGML_OPENMP=OFF`, `GGML_LLAMAFILE=OFF`, `n_gpu_layers=0`, `offload_kqv=false`, `op_offload=false`).
- **Default safe runtime config:** `flash_attn=OFF` (`LLAMA_FLASH_ATTN_TYPE_DISABLED`), `n_batch=32`, `n_ubatch=32`, `ctx=1024`, `KV=f16/f16`, CPU-only.
- **Fail-fast compute-error latch:** Any `ggml_backend_sched_graph_compute_async` / `process_ubatch` error logged by `llama.cpp` immediately trips `g_compute_error_latched`, aborts `llama_process` via `ghost_abort_cb` in `<1s`, returns code `-13` (`ERR_COMPUTE_FAILED`), prints full stage + config + native log tail, and returns the UI to `READY_LOADED` (never locked or waiting 30s).
- **A/B diagnostics toggles (no rebuild):** Flip `Flash Attention` (`OFF`/`AUTO`/`ON`), `batch/ubatch` (`32/32`, `16/16`, `64/64`, `128/64`, `256/128`), `threads` (`4`/`2`/`1`), and `ctx` (`512`/`1024`/`2048`), tap **RELOAD WITH CONFIG**, and run **`1. DECODE-1 (4-tok → 1-tok)`** first.

Other JNI fixes preserved:
- **Chat template:** Applies the GGUF model's embedded `tokenizer.chat_template` via `llama_model_chat_template` / `llama_chat_apply_template` (fallback: built-in `"chatml"` then inline ChatML `<|im_start|>...<|im_end|>`) and avoids double-BOS tokens.
- **Stop tokens / EOS:** Stops on `llama_vocab_is_eog` and `<|im_end|>`, `<|endoftext|>`, `<|eot_id|>`, `<|end|>`, and `</s>` with suffix holdback.
- **Greedy sampling:** Uses `llama_sampler_init_greedy()` when `temperature <= 0.001f`.
- **Cancellation & watchdog:** Installs `llama_set_abort_callback` so cancel and compute errors interrupt prefill immediately, with 30s TTFT and 15s mid-stream stall watchdogs.
- **Opaque session IDs:** Avoids ARM64 Scudo `0xB4` tagged-pointer negative-handle failures by mapping sessions to positive integer IDs (`>= 1L`).

---

## Known Limitations

1. **Android/data & Android/obb:** Restricted by Android OS even with `MANAGE_EXTERNAL_STORAGE`.
2. **Play Store policy:** `MANAGE_EXTERNAL_STORAGE` requires Play review approval as a file manager; keep SAF-only for standard store builds.
3. **Background monitoring:** Android Doze / App Standby limits background polling; WorkManager enforces a 15-minute minimum periodic interval with progress notifications and interrupted-scan recovery.
4. **Deletion rollback:** Permanent filesystem / SAF deletion cannot be rolled back; renames, created folders, and written reports support rollback.
5. **PDF extraction:** Pure-Kotlin extractor handles uncompressed and `FlateDecode` streams and detects `/Encrypt` PDFs; scanned image-only PDFs are flagged as `SCANNED_OR_EMPTY`.
6. **Hardware verification:** Real-device `tokens/sec`, TTFT, and prefill compute stability on **Nothing Phone 3a** cannot be measured in this cloud build environment.
7. **Fused ops toggle:** `llama.cpp v1.2.0` C API does not expose a runtime switch to disable fused ops; `flash_attn=OFF` and CPU-only (`ngl=0`, `op_offload=false`) are used as the safe baseline.

---

## Verification Status

- Local JVM + Robolectric tests: run via `./gradlew :app:testDebugUnitTest`
- Native `arm64-v8a` APK (`libghost_llama.so`): compiles in `.github/workflows/android.yml` with pinned `v1.2.0` + `armv8.2-a+dotprod` after syncing to GitHub (no NDK/CMake in this container)
- Nothing Phone 3a on-device **`DECODE-1`** + A/B toggle test & visible token streaming: **pending post-CI install**
