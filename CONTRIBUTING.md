# Contributing to VeVôlei

Thank you for your interest in contributing to VeVôlei!

## Project Structure
- `shared/` — Kotlin Multiplatform (`commonMain` / `commonTest`) containing state models, reducer, PIN validation, idempotency cache, debouncer, and API DTOs.
- `androidApp/` — Android host app (Jetpack Compose, embedded Ktor CIO HTTP/WebSocket server, `LocalOnlyHotspot`, CameraX + `MediaCodec` replay buffer, Media3 Transformer exporter, thermal monitor, and vanilla HTML/CSS/JS web remote in `src/main/assets/web/`).

## Prerequisites
- JDK 17+
- Android SDK 34 (`minSdk 26`, `targetSdk 34`)

## Local Verification
Before opening a pull request, run:

```bash
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug
```

If you modify networking, serialization, Media3, or ProGuard rules, also verify:

```bash
./gradlew :androidApp:assembleRelease
```

## Guidelines
- Keep `shared/commonMain` free of Android-specific dependencies so future clients (ESP32, Wear OS, iOS, Desktop) can share the same contract.
- Keep all user-facing text localized in both English (`res/values/strings.xml`) and Brazilian Portuguese (`res/values-pt-rBR/strings.xml`), and keep the web remote (`assets/web/i18n.js`) in sync.
- Never commit keystores (`*.jks`, `*.keystore`), `local.properties`, APKs, or personal credentials.
- For hardware-dependent features (`LocalOnlyHotspot`, CameraX/`MediaCodec`, thermal throttling), describe what device and Android version you tested on in your PR.
