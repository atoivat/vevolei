# Privacy Policy — VeVôlei

*Last updated: 2026-12-30 · [Português (BR) abaixo ↓](#política-de-privacidade--vevôlei)*

## English

VeVôlei is an **offline-first** Android scoreboard application.

- **No Cloud / No Internet Required:** Scores, settings, replay videos, and remote control traffic stay exclusively on your host device and its local Wi-Fi hotspot (`LocalOnlyHotspot`).
- **No Analytics, Telemetry, or Ads:** VeVôlei does not collect, transmit, or sell any personal data or usage analytics.
- **Local Data Storage:**
  - Scoreboard state and user preferences are stored locally via Android DataStore.
  - Temporary replay segments are stored inside the app's private cache directory and automatically overwritten/cleaned up.
  - Exported clips are saved to your device's gallery under `Movies/VeVolei`.

### Permissions Explained
| Permission | Why It Is Used |
| --- | --- |
| `NEARBY_WIFI_DEVICES` (Android 13+) / `ACCESS_FINE_LOCATION` (Android ≤12) | Required by Android to start `LocalOnlyHotspot` for local court remotes. VeVôlei does not track or store your location. |
| `CAMERA` | Optional replay ring buffer and on-demand Check Framing screen. Off by default. |
| `RECORD_AUDIO` | Optional AAC microphone audio track inside replay clips. Off by default. |
| `POST_NOTIFICATIONS` (Android 13+) | Displays the required foreground-service notification while hotspot/server or camera is active. |
| `WRITE_EXTERNAL_STORAGE` (Android ≤9) | Saves exported replay clips to `Movies/VeVolei` on legacy Android versions. |

---

## Política de Privacidade — VeVôlei

O VeVôlei é um aplicativo Android de placar **100% offline**.

- **Sem Nuvem / Sem Internet:** Placares, configurações, vídeos de replay e comandos remotos permanecem exclusivamente no celular principal e no hotspot Wi-Fi local (`LocalOnlyHotspot`).
- **Sem Telemetria, Rastreamento ou Anúncios:** O VeVôlei não coleta, envia nem compartilha dados pessoais ou métricas de uso.
- **Armazenamento Local:**
  - O placar e as preferências são salvos localmente via Android DataStore.
  - Segmentos temporários de replay ficam no cache privado do app e são apagados/substituídos automaticamente.
  - Clipes exportados são salvos na galeria do aparelho em `Movies/VeVolei`.

### Permissões Utilizadas
| Permissão | Finalidade |
| --- | --- |
| `NEARBY_WIFI_DEVICES` (Android 13+) / `ACCESS_FINE_LOCATION` (Android ≤12) | Exigida pelo Android para iniciar o `LocalOnlyHotspot`. O app não rastreia nem armazena localização. |
| `CAMERA` | Buffer opcional de replay e tela de Enquadramento. Desligada por padrão. |
| `RECORD_AUDIO` | Áudio opcional (AAC) nos clipes de replay. Desligado por padrão. |
| `POST_NOTIFICATIONS` (Android 13+) | Exibe a notificação obrigatória do serviço em primeiro plano enquanto servidor/hotspot ou câmera estiverem ativos. |
| `WRITE_EXTERNAL_STORAGE` (Android ≤9) | Salva clipes exportados em `Movies/VeVolei` em versões antigas do Android. |
