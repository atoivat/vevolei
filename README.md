# VeVôlei

Offline-first Android volleyball scoreboard powered by Kotlin Multiplatform (`shared`), Jetpack Compose, an embedded Ktor CIO HTTP/WebSocket server, and a rolling 60-second CameraX + MediaCodec replay buffer.

<p align="center">
  <img src="docs/vevolei-showcase.jpg" alt="VeVôlei — placar e replay no seu celular" width="420" />
</p>

*[Leia em Português (BR) abaixo ↓](#português-br)*

---

## English

### Features
- **Raw Scoreboard (0–999):** Split Red vs Blue display supporting portrait and landscape orientations. Direct touch controls: tap (`+1`), swipe up (`+1`), long-press or swipe down (`-1`).
- **Display Modes:**
  - **Standard Mode:** High-contrast 50/50 split screen.
  - **Neon Strip Mode:** Pure black `#000000` background with bright glowing digits and forced max screen brightness (automatically dimmed only on `CRITICAL` thermal status).
- **Zero-Install Web Remote:** Embedded Ktor CIO server serves a lightweight vanilla HTML/CSS/JS remote over Android's `LocalOnlyHotspot` — no internet, cloud relay, or client app installation required.
- **1-2-3 Pairing Overlay:** Step **1** (Wi-Fi QR), Step **2** (fallback URL QR), and Step **3** (4-digit session PIN). Auto-dismisses once a client unlocks with the valid PIN.
- **Replay Ring Buffer (Optional):**
  - Off by default on launch; **front camera default** (toggleable front/rear inside **Check Framing**).
  - 720p @ 30fps H.264 rolling MP4 segments (up to 60s), with **optional AAC audio** (off by default to save battery; mic state remembered across camera toggles).
  - Fast zero-reencode splicing for single-camera clips; automatic **AndroidX Media3 Transformer** normalization when a clip mixes front/rear orientations or audio tracks.
  - Hold the center Movie icon (or the web remote button) for **3 seconds** to export directly to `Movies/VeVolei`.
- **Thermal Protection:** Monitors Android `PowerManager.ThermalStatus` (API 29+), warns host and connected clients at `MODERATE`/`SEVERE`, and pauses the camera + dims brightness at `CRITICAL`.
- **Battery & UX Safeguards:** Hotspot/server, camera, and mic all start OFF by default. The foreground notification appears only while hotspot/server or camera is active.
- **Bilingual (EN / PT-BR):** Host follows the Android system locale; web remote follows each client browser's language automatically.

### Architecture
```text
shared/        # KMP commonMain domain state, reducer, PIN, idempotency, debounce, DTOs
androidApp/
  data/        # DataStore persistence (scores & settings)
  network/     # LocalOnlyHotspot manager, dynamic IPv4 lookup, ZXing QR generator
  server/      # Embedded Ktor CIO HTTP/WebSocket server & per-IP PIN rate limiter
  service/     # LifecycleService (dynamic foreground notification, WakeLock, orchestration)
  camera/      # CameraX + MediaCodec H.264/AAC rolling buffer & MediaStore/Media3 exporter
  thermal/     # API 29+ ThermalStatus monitor
  ui/          # Jetpack Compose scoreboard, 1-2-3 QR overlay, Check Framing screen
  assets/web/  # Vanilla HTML/CSS/JS zero-install web remote
```

### API Contract (ESP32 / Smartwatch Friendly)
- `GET /api/state` — Read-only snapshot (scores, sidesSwapped, camera/buffer state, clip status, thermal level, `sessionId`). No PIN required.
- `POST /api/auth` — `{ "pin": "1234" }` — Validates the 4-digit PIN and dismisses the host pairing overlay.
- `POST /api/score` — `{ "team": "red" | "blue", "delta": 1 | -1, "pin": "1234", "idempotencyKey": "<uuid>" }`
- `POST /api/reset` — `{ "pin": "1234", "idempotencyKey": "<uuid>" }`
- `POST /api/clip/save` — `{ "pin": "1234", "idempotencyKey": "<uuid>", "durationSec": 30 }`
- `WS /ws` — Real-time state snapshot stream (read-only).

Mutating endpoints enforce a 4-digit PIN, per-IP brute-force lockout (5 failures → 30s cooldown), idempotency key TTL (`10s`), and per-action debounce (`250ms`).

### Known `LocalOnlyHotspot` Notes
- Android assigns a random SSID and password per hotspot session and does **not** share the host phone's mobile data.
- Captive portal probes (`/generate_204`, `/hotspot-detect.html`) are redirected best-effort, so QR Code **2** is the reliable fallback.
- On client phones, keeping mobile data active on a "No internet" Wi-Fi network depends on the OS/browser (Android usually offers *"Stay connected"*; iOS uses *Wi-Fi Assist / Connectivity Assist*).

### Build & Run
**Prerequisites:** JDK 17+, Android SDK 34 (`minSdk 26`, `targetSdk 34`).

```bash
# Run all unit tests and build debug APK
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug

# Install on a connected device
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk

# Optional USB remote testing without switching Wi-Fi
adb forward tcp:8080 tcp:8080
# Open http://localhost:8080
```

### Signed Release Builds
Release builds enable R8 minification and resource shrinking. Configure signing via environment variables (used by GitHub Actions on `v*` tags) **or** `local.properties` (never commit keystores):

| Env Var | `local.properties` Key |
| --- | --- |
| `VEVOLEI_KEYSTORE_PATH` | `keystore.path` |
| `VEVOLEI_KEYSTORE_PASSWORD` | `keystore.password` |
| `VEVOLEI_KEY_ALIAS` | `key.alias` |
| `VEVOLEI_KEY_PASSWORD` | `key.password` |

```bash
./gradlew :androidApp:assembleRelease
```

### Privacy, Contributing & License
- [Privacy Policy (`PRIVACY.md`)](PRIVACY.md)
- [Contributing Guide (`CONTRIBUTING.md`)](CONTRIBUTING.md)
- [MIT License (`LICENSE`)](LICENSE)

---

## Português (BR)

### Recursos
- **Placar Livre (0–999):** Divisão Vermelho x Azul em retrato e paisagem. Controles por toque: tocar (`+1`), arrastar para cima (`+1`), segurar ou arrastar para baixo (`-1`).
- **Modos de Exibição:**
  - **Modo Padrão:** Alto contraste 50/50.
  - **Modo Neon:** Fundo preto puro `#000000`, dígitos brilhantes e brilho máximo automático (reduzido apenas em superaquecimento `CRITICAL`).
- **Controle Remoto Zero-Instalação:** Servidor Ktor CIO embutido via `LocalOnlyHotspot` — sem internet, sem nuvem e sem instalar nada nos celulares dos jogadores.
- **Conexão 1-2-3:** Passo **1** (QR do Wi-Fi), Passo **2** (QR do link alternativo) e Passo **3** (PIN de 4 dígitos). Fecha automaticamente assim que o cliente digita o PIN correto.
- **Buffer de Replay (Opcional):**
  - Desligado por padrão ao abrir o app; **câmera frontal padrão** (troca frontal/traseira na tela **Enquadramento**).
  - Segmentos MP4 H.264 720p @ 30fps (até 60s), com **áudio AAC opcional** (desligado por padrão para economizar bateria; o estado do microfone é lembrado entre ativações da câmera).
  - Concatenação instantânea sem re-encode para mesma câmera e normalização automática via **Media3 Transformer** quando há troca de câmera/orientação ou áudio misto.
  - Segure o ícone de Filme no centro (ou o botão no controle web) por **3 segundos** para salvar em `Movies/VeVolei`.
- **Proteção Térmica e Bateria:** Monitora `PowerManager.ThermalStatus` (API 29+). Servidor/hotspot, câmera e microfone começam desligados, e a notificação fixa só aparece enquanto o servidor ou a câmera estiverem ativos.
- **Bilíngue (EN / PT-BR):** O app segue o idioma do Android; o controle web segue automaticamente o idioma do navegador de cada celular.

### Como Compilar
**Pré-requisitos:** JDK 17+, Android SDK 34 (`minSdk 26`, `targetSdk 34`).

```bash
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

### Privacidade, Contribuição e Licença
- [Política de Privacidade (`PRIVACY.md`)](PRIVACY.md)
- [Guia de Contribuição (`CONTRIBUTING.md`)](CONTRIBUTING.md)
- [Licença MIT (`LICENSE`)](LICENSE)
