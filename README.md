# GHOST//WORKER

**YOUR DEVICE. YOUR DATA. YOUR AGENT.**

Local-first, strictly offline native Android autonomous file-intelligence and automation agent built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager, Android Storage Access Framework (SAF), and an ARM64-v8a `llama.cpp` JNI runtime.

---

## Core Architecture & Philosophy

Every task follows the deterministic pipeline:

```
PERCEIVE → UNDERSTAND → PLAN → VERIFY → EXECUTE → REMEMBER
```

- **Zero Cloud AI APIs** — no network calls, no `INTERNET` permission in `AndroidManifest.xml`, no Firebase.
- **Zero Broad Storage Permissions** — uses strictly user-granted Android Storage Access Framework (`OpenDocumentTree`) URIs.
- **No Mock LLM Output** — if `libghost_llama.so` or a `.gguf` model is missing, the app reports the real runtime state honestly in **English + Bangla** while all deterministic engines remain fully operational.
- **Engine Labeling** — summaries, Q&A answers, and command plans explicitly display whether `LOCAL GGUF`, `EXTRACTIVE FALLBACK`, or `DETERMINISTIC PLANNER` produced the result.
- **Guardian Security Model (L0–L4)** — Level 0 READ, Level 1 ANALYZE, Level 2 PROPOSE, Level 3 APPROVED EXEC, Level 4 RESTRICTED (explicit extra confirmation for destructive deletes). Document text is quarantined inside untrusted-data boundaries to resist prompt injection.

---

## Native Build via GitHub Actions CI (`.github/workflows/android.yml`)

Because the cloud container lacks Android NDK/CMake, native compilation of `libghost_llama.so` is automated via GitHub Actions:

1. Sets up **JDK 21** (required for Robolectric SDK 36), **Android SDK**, **NDK r26+ (`26.3.11579264`)**, and **CMake `3.22.1`**.
2. Shallow-clones `ggml-org/llama.cpp`.
3. Runs `./gradlew :app:testDebugUnitTest`.
4. Assembles the `arm64-v8a` debug APK with:
   ```bash
   ./gradlew :app:assembleDebug \
     -PGHOST_BUILD_NATIVE=true \
     -PLLAMA_CPP_DIR=/path/to/llama.cpp
   ```
5. Unzips `app-debug.apk`, lists `lib/arm64-v8a/*`, and **fails loudly** if `lib/arm64-v8a/libghost_llama.so` is missing.
6. Uploads `ghostworker-arm64-debug-apk` and `ghostworker-unit-test-results` as workflow artifacts.

Non-native builds (`./gradlew :app:assembleDebug`) continue to compile cleanly everywhere without NDK and honestly report `NO NATIVE LIB`.

---

## Model Installation — Qwen3-1.7B-Instruct (Q4_K_M)

- **Expected file size:** ~1.1 GB – 1.2 GB (`Qwen3-1.7B-Instruct-Q4_K_M.gguf`)
- **Recommended free storage:** ≥ 2.5 GB (copy + headroom)
- **Estimated RAM usage (ctx 2048):** ~1.5 GB – 1.9 GB on an 8 GB device (Nothing Phone 3a)
- **Where to place it:** `Internal Storage/Download/` or `Documents/Models/` (no automatic download ever occurs)
- **In-app flow:** Open **GHOST//WORKER → BRAIN → INSTALL / VERIFY** to pick via SAF (zero duplicate disk space) or copy into app-private storage with real free-space checks and progress. `GgufHeaderParser` verifies the magic header (`0x46554747`), version, architecture, model name, quantization (`Q4_K_M`, etc.), and tensor count.

---

## Known Limitations

1. **Background monitoring:** Android Doze and SAF restrictions prohibit guaranteed real-time `FileObserver` monitoring across SAF document trees; GHOST//WORKER uses WorkManager periodic jobs (minimum 15 minutes) plus manual rescans.
2. **Deletion rollback:** SAF `DocumentFile.delete()` is permanent and cannot be rolled back; renames, created folders, and written reports support rollback.
3. **PDF extraction:** The pure-Kotlin PDF extractor handles uncompressed and `FlateDecode` text streams and detects `/Encrypt` PDFs. Scanned image-only PDFs require OCR and are flagged honestly as `SCANNED_OR_EMPTY`.
4. **Model RAM use:** Keeping a 1.7B Q4_K_M model resident consumes ~1.5–1.9 GB RAM; lazy loading, manual unload, and Android `onTrimMemory`/`onLowMemory` auto-unload are enabled.
5. **Hardware benchmarking:** Tokens/sec inference speed on a physical **Nothing Phone 3a** has not been measured in this cloud environment.

---

## Verification Status

- Local JVM + Robolectric tests: run via `./gradlew :app:testDebugUnitTest`
- Native `arm64-v8a` APK & `libghost_llama.so` bundling: defined in `.github/workflows/android.yml` (executes once pushed to GitHub)
- Physical Nothing Phone 3a real-device GGUF inference: **not yet verified**
