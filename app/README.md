# GHOST//WORKER

> **Offline-first, native Android (Kotlin / Jetpack Compose M3) AI file agent and local LLM companion for Nothing Phone 3a (8GB/256GB, Snapdragon 7s Gen 3).**

---

## What It Is
GHOST//WORKER is a strict, local-first intelligence agent operating with **zero `INTERNET` permission**. All AI inference runs locally on device via the embedded ARM64-v8a `llama.cpp` JNI runtime (running **Qwen2.5-1.5B-Instruct Q4_K_M**). File management uses Storage Access Framework (SAF) multi-folder trees, MediaStore, and optional `MANAGE_EXTERNAL_STORAGE` for sideloaded personal power-user builds.

---

## Proven On-Device State & Architecture
- **Inference Engine:** `llama.cpp v1.2.0` (armv8.2-a + dotprod), active config `fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`. RAW completion `10.5 tok/s`, TTFT `180ms`.
- **Core Modules:** Home, Files, Brain, Workflows, Memory, Activity/Log, Config.
- **Security & Approval:** Guardian L0–L4 authorization gates, strict Action Grounding ("no receipt, no action claim"), SAF path overlap deduplication (1000 double-counted mirror files collapsed to 575 unique).
- **Voice Jarvis:** Natural MALE voice preference (`en-GB` preferred, pitch `0.85`, rate `0.95`), script-aware text sanitizer (Bangla Unicode runs separated from English phonemes), push-to-talk on-device STT, and voice audition/verdict system.

---

## Features & Implementation Status

| Feature | Status | Notes |
| :--- | :--- | :--- |
| **Local GGUF Chat & Memory** | `PROVEN ON DEVICE` | Qwen2.5-1.5B-Instruct Q4_K_M, strict ChatML template, source/date memory recall, auto-reload when warm. |
| **Deterministic Commands** | `PROVEN ON DEVICE` | Instant execution for battery, storage, torch, alarm, reminders, and memory save/recall. |
| **Action Grounding & Approval** | `PROVEN ON DEVICE` | Multi-turn slots, forbidden-claim blocker, explicit L3/L4 approval queues, receipts, and undo. |
| **Organise Music by Language** | `PROVEN ON DEVICE` | Scans `Download/snaptube/snaptube audio`, classifies via ID3/script/hints into `Bangla / English / Hindi / Unknown`. |
| **SAF & Overlap Handling** | `PROVEN ON DEVICE` | Subtree auth matching, canonical file deduplication across overlapping parents/children, 0 false duplicates. |
| **Voice Jarvis (TTS & STT)** | `PROVEN ON DEVICE` | Natural male prosody, script splitter, push-to-talk on-device speech recognition. |
| **Terminal Sandbox** | `PROVEN ON DEVICE` | Allow-listed shell commands, approval queue, terminal log inspection. |
| **Daily Brief & Curiosity** | `PROVEN ON DEVICE` | Local insights, daily curiosity questions (skippable), local health metrics. |

---

## Model Setup
1. Download official GGUF: **Qwen2.5-1.5B-Instruct-Q4_K_M.gguf** from Hugging Face.
2. In app, tap **Install / Verify**, pick the `.gguf` file (or copy to app-private storage).
3. Proven default inference config: `fa=AUTO`, batch/ubatch `16/16`, threads `4`, context `1024`.

---

## Permissions Table

| Permission | Type | Why It Is Requested |
| :--- | :--- | :--- |
| `POST_NOTIFICATIONS` | Runtime (API 33+) | Optional notifications when background or pending workflow execution completes. |
| `RECORD_AUDIO` | Dangerous (Runtime) | Requested *only* when you tap the push-to-talk mic button. |
| `MANAGE_EXTERNAL_STORAGE` | Special (Optional) | ZArchiver-style All Files Access for power-user shared storage scans (SAF multi-folder always active as fallback). |
| `INTERNET` | **NONE** | **Deliberately omitted.** GHOST//WORKER operates strictly offline with zero network connectivity. |

---

## Safety & Honesty Rules
1. **No Action Claim Without Receipt:** Free-chat generation cannot promise or claim device changes without a verified tool receipt.
2. **Explicit Approval:** No file moves or deletes occur without owner tapping Approve.
3. **Duplicate Protection:** Overlapping root mirrors are excluded from duplicate deletion proposals.
4. **Zero Cloud Telemetry:** All data remains 100% private in local Room v2 database and app-private storage.

---
*Date: December 2026 · Version 1.0.0 · License: MIT / Apache 2.0*
