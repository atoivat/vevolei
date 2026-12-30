# Requirements Document: Volleyball Scoreboard (VeVôlei)

## 1. Overview
A lightweight, offline-first Android scoreboard application powered by KMP (shared domain/state) and an embedded Ktor CIO HTTP/WebSocket server. Any phone on the court can act as a zero-install web remote via the server phone's `LocalOnlyHotspot`. Designed so future ESP32 and smartwatch clients can use the same HTTP/WebSocket API.

## 2. Architecture & Tech Stack
- **Core / Shared (`commonMain`):** Kotlin Multiplatform (KMP) for score state, reset logic, PIN validation, idempotency tracking, debouncing, and API DTOs.
- **Server (`androidMain`):** Embedded Ktor CIO (HTTP + WebSocket) running inside an Android Foreground Service with `WakeLock`.
- **Networking:** Android `WifiManager.startLocalOnlyHotspot()` (no mobile data sharing, offline-capable).
- **Video Buffer (`androidMain`):** CameraX + hardware `MediaCodec` circular buffer (720p @ 30fps, max 60s), `MediaStore` export to gallery.
- **UI:** Jetpack Compose (Android host) + lightweight vanilla HTML/CSS/JS served statically by Ktor for remote clients.

## 3. Functional Requirements

### 3.1 Scoreboard Display Modes (Host Phone)
- **Raw Points Only:** Two independent numeric counters (Red vs. Blue). No automated set/tie-break rules; players manage match logic manually.
- **Standard Mode:**
  - Split screen: 50% Red, 50% Blue.
  - High-contrast large numbers.
  - Supports both Portrait and Landscape orientations.
- **Neon Strip Mode:**
  - Designed for 10–20m outdoor/indoor visibility.
  - Pure black (`#000000`) background, huge digits with neon outlines/strokes (Red & Blue), screen brightness forced to max (configurable override).
- **Screen Awake:** Keep screen on (`FLAG_KEEP_SCREEN_ON`) while the scoreboard is active.

### 3.2 Connection & Discovery
- **Local Hotspot:** Host starts `LocalOnlyHotspot` and displays a dismissible/toggleable setup overlay containing:
  1. **QR Code 1:** Wi-Fi credentials (`WIFI:T:WPA;S:<ssid>;P:<pass>;;`).
  2. **QR Code 2 (Fallback):** Remote URL (`http://<host_ip>:<port>`).
- **Captive Portal (Best-Effort):** Ktor intercepts common OS connectivity check endpoints (e.g., `/generate_204`, `/hotspot-detect.html`) and redirects to the remote control web UI so phones connecting to the hotspot are prompted to open it automatically.
- **Quick Re-open:** Host UI includes a small button to re-open the QR codes / setup overlay at any time.

### 3.3 Client Security & Reliability
- **Client Lock PIN:** Host generates/configures a 4-digit numeric PIN required by clients before issuing state-changing commands.
- **Idempotency Keys:** Every state-mutating request (`+1`, `-1`, `reset`, `save_clip`) includes a unique client-generated UUID. The server ignores duplicate keys within a short TTL window (e.g., 10s).
- **Debouncing:** Server enforces a short cooldown per team/action (e.g., 250ms), and clients briefly disable buttons after tap to prevent double-scoring or ESP32 switch bounce.
- **Real-Time Sync:** WebSocket pushes state updates to all connected clients immediately when the score changes or a clip save status updates.

### 3.4 Remote Client Controls (Zero-Install Web App)
- **Score Controls:** Large, thumb-friendly `+` and `-` buttons for Red and Blue teams.
- **Reset Match:** Dedicated reset action requiring an explicit confirmation modal/dialog.
- **Save Last Clip (Replay Buffer):**
  - Requires holding a button for **3 seconds** with a circular progress indicator.
  - Triggers host to save the last *N* seconds (configurable up to **60s max**) from the camera ring buffer directly to the host phone's gallery (`MediaStore`).
  - Client receives status feedback (`Saving` → `Saved` / `Failed`).

### 3.5 Camera Framing Check (Host Phone)
- **No Always-On Preview:** During normal gameplay, the camera feeds directly into the encoder without rendering a viewfinder onto the scoreboard UI.
- **On-Demand Preview Button:** A dedicated **"Check Framing"** button on the host app temporarily displays the live camera preview so players can align the phone on the court.
- **Return to Scoreboard:** Players explicitly return to the scoreboard screen before starting/resuming play so the display stays uncluttered and avoids extra GPU overhead.

## 4. Non-Functional Requirements & Battery Optimizations
- **Camera Pipeline:**
  - Toggleable (app can run in scoreboard-only mode with zero camera overhead).
  - Fixed target: **720p @ 30fps** (H.264/H.265 hardware encoding via `MediaCodec`).
  - Rolling disk/cache segments (e.g., 5–10s fMP4/TS chunks) concatenated on save to keep RAM usage low and allow uninterrupted recording while flushing.
- **Thermal Management:** Monitor Android `PowerManager.ThermalStatus`; notify connected clients and optionally step down resolution/FPS or brightness if the device reaches severe thermal levels.
- **Persistence:** Score survives screen rotation and minor background interruptions.

## 5. Future-Proof API Contract (for ESP32 & Smartwatches)
Minimal JSON-over-HTTP endpoints alongside WebSocket:
- `GET /api/state` — Current scores, PIN status, camera buffer state, thermal warning flag.
- `POST /api/score` — `{ "team": "red" | "blue", "delta": 1 | -1, "pin": "1234", "idempotencyKey": "<uuid>" }`
- `POST /api/reset` — `{ "pin": "1234", "idempotencyKey": "<uuid>" }`
- `POST /api/clip/save` — `{ "durationSec": 60, "pin": "1234", "idempotencyKey": "<uuid>" }`
- `WS /ws` — Broadcasts state updates to connected clients.

## 6. Out of Scope (v1)
- Automated volleyball match/set/serving rules.
- Cloud relay / internet-based remote control.
- BLE GATT server (planned as a future add-on for ESP32/Wear OS).
