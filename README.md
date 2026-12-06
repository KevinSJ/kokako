<div align="center">

<img src="docs/images/icon.png" alt="Kokako Icon" width="128" height="128" />

# Kokako

**Cross-Platform HTTP/HTTPS Proxy, Mock Workbench & Mobile Testing Studio**

Built with **Kotlin Multiplatform** & **Compose Multiplatform** for **macOS** and **Linux**

[![CI](https://github.com/KevinSJ/kokako/actions/workflows/ci.yml/badge.svg)](https://github.com/KevinSJ/kokako/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/KevinSJ/kokako?include_prereleases&label=release&color=6366F1)](https://github.com/KevinSJ/kokako/releases/tag/v0.1)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](LICENSE)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF.svg)](https://kotlinlang.org)
[![Compose Multiplatform](https://img.shields.io/badge/Compose-1.13.0-4285F4.svg)](https://www.jetbrains.com/compose-multiplatform/)

</div>

---

Kokako is a modern, self-contained native desktop alternative to [Lyrebird](https://github.com/Meituan-Dianping/lyrebird). Named after New Zealand's endemic Kōkako — renowned for its haunting, resonant forest song — it intercepts, inspects, mocks, throttles, modifies, checks, and records HTTP/HTTPS mobile & desktop traffic with **zero external `mitmproxy` or Python dependencies** — powered by a built-in Netty MITM proxy, BouncyCastle Root CA, Ktor REST/direct-mock server, SQLite EventBus, Rhino JS extension runtime, and dual-theme native Compose UI.

<div align="center">
  <img src="docs/images/screenshot-inspector.png" alt="Kokako Inspector with Live Traffic and Diff Mode" width="100%" />
</div>

---

## Key Capabilities

### Complete Lyrebird Workbench Parity
- **Zero-Dependency HTTP/HTTPS MITM Proxy** (`:4272`): Self-contained Netty HTTP/HTTPS proxy with on-the-fly per-host X.509 certificate signing via an embedded BouncyCastle Root CA (`~/.kokako/ca/`), WebSocket passthrough, gzip/deflate/Brotli/Zstandard decoding, and an onboard **`http://mitm.it`** / **`http://kokako.ca`** certificate portal.
- **Direct-Connect & Mock Engine** (`:9090`): Works both as an explicit HTTP/HTTPS proxy and via direct URL rewriting (`/mock/https://...` or `MKScheme`/`MKOriginHost`/`MKOriginPort` headers).
- **Normal & Record Modes**: Record live traffic directly into your active mock group for instant deterministic replay.
- **Diff Mode**: When a mock hits and Diff Mode is active, Kokako queries the real upstream backend in parallel and shows a **side-by-side color-coded JSON Diff** in the Inspector.
- **Data Manager**:
  - `.lyrebird_prop`-compatible storage layout (`~/.kokako/mock_data/`)
  - Hierarchical Group & Mock Data tree with **3-level `super_id` inheritance**
  - **v1 Simple** (`{"request.url": "regex"}`) and **v2 Boolean** (`must` / `must_not` + `match` / `exists`) rules with strict AND / OR multi-value JSONPath (`$.items[*].title`) matching
  - Dynamic response template rendering (`{{now}}`, `{{timestamp}}`, `{{uuid}}`, `{{request.*}}`)
  - Labels, Copy / Cut / Paste / Duplicate, **Conflict Detection**, and **`.lb` Snapshot Import / Export**
  - **Temporary Mocks (`M`)**: One-click in-memory overrides from Inspector evaluated before persistent groups.
- **Extensions Studio (Checkers, Modifiers & Patchers)**:
  - Live-reloaded JavaScript scripts (`~/.kokako/checkers/`) with `onRequest`, `onRequestUpstream`, `onResponseUpstream`, `onResponse`, `onEvent`, `encoder`, `decoder`, `killFlow`, `issue`, and `log`.
  - Preloaded with 5 ready-to-use examples (`img_size.js`, `duplicate_requests.js`, `add_request_param.js`, `add_response_header.js`, `block_analytics.js`).
- **Notice Center**: Real-time grouped alerts (`Notifications` & `Not Remind` muted tabs) with repeat counters.
- **Bandwidth Simulation**: Throttle responses to `UNLIMITED`, `2G (10 KB/s)`, `2.5G (35 KB/s)`, `3G (120 KB/s)`, or `4G (1.5 MB/s)`.
- **SQLite Event Inspector**: Persists `flow`, `notice`, and `system` events in `~/.kokako/events.db` with channel filters, multi-keyword search, pagination, DB size indicator, and JSON export.
- **Built-in Plugins**: Real-time **API Coverage Tracker** (normalized `{id}`/`{uuid}` endpoint stats & export) and **Mobile Connect QR Portal**.

### Added Enhancements
- **HAR 1.2 Export**: Export all captured flows or checked selections directly as standards-compliant `.har` archives from the Inspector toolbar (`⌘E` / `Ctrl+E`) or `GET`/`POST /api/har/export`.
- **Host Exclusion (Raw TCP Passthrough)**: Exclude sensitive, certificate-pinned, or noisy domains using exact hosts, wildcards (`*.apple.com`, `ocsp.*`), `host:port`, or `regex:...` — plus quick Inspector actions, a live rule tester, and 1-click presets (`Apple Services`, `Google / GMS`, `Localhost`). Excluded HTTPS tunnels bypass TLS MITM completely via raw socket relay.
- **Platform-Native Desktop Experience**: Dual **Obsidian Dark** & **Porcelain Light** themes, draggable split panes, native macOS screen menu bar & `⌘` shortcuts, Linux `Ctrl+` shortcuts, and native file dialogs.

---

## Screenshots

<table>
  <tr>
    <td width="50%">
      <strong>Data Manager — Tree, Match Rules & Templates</strong><br/>
      <img src="docs/images/screenshot-datamanager.png" alt="Kokako Data Manager" />
    </td>
    <td width="50%">
      <strong>Extensions Studio & Notice Center</strong><br/>
      <img src="docs/images/screenshot-extensions.png" alt="Kokako Extensions and Notice Center" />
    </td>
  </tr>
  <tr>
    <td width="50%">
      <strong>Host Exclusion Manager & Live Rule Tester</strong><br/>
      <img src="docs/images/screenshot-settings.png" alt="Kokako Host Exclusion Settings" />
    </td>
    <td width="50%">
      <strong>Porcelain Light Theme</strong><br/>
      <img src="docs/images/screenshot-light.png" alt="Kokako Light Theme" />
    </td>
  </tr>
</table>

---

## Installation

Download native installers from [**Releases v0.1**](https://github.com/KevinSJ/kokako/releases/tag/v0.1):

| Platform | Artifact | Notes |
| --- | --- | --- |
| **macOS** | `Kokako-v0.1-macos-arm64.dmg` | Drag **Kokako.app** to `/Applications` (includes bundled JRE) |
| **Linux (Debian / Ubuntu)** | `Kokako-v0.1-linux-x64.deb` | Install via `sudo apt install ./Kokako-v0.1-linux-x64.deb` |
| **Linux (Portable)** | `Kokako-v0.1-linux-x64.tar.gz` | Extract and run `./bin/Kokako` |

### Trusting the Kokako Root CA (for HTTPS Inspection)
When Kokako starts, it generates your local Root CA in `~/.kokako/ca/kokako-ca.crt`.
- **Mobile devices (iOS / Android)**: Set your device HTTP proxy to `<Your-LAN-IP>:4272`, scan the QR code inside Kokako (or open `http://mitm.it` / `http://kokako.ca`), and install & trust the certificate.
- **macOS (iOS Simulator & Android Emulator)**:
  ```bash
  # Trust Kokako Root CA on all booted iOS Simulators and running Android Emulators (incl. Android 14+ APEX Conscrypt)
  ./scripts/setup-emulator-ca.sh

  # Or target a specific platform / automatically configure Android Emulator HTTP proxy (10.0.2.2:4272)
  ./scripts/setup-emulator-ca.sh --ios
  ./scripts/setup-emulator-ca.sh --android --set-proxy
  ```
- **macOS (Host Keychain)**:
  ```bash
  sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain ~/.kokako/ca/kokako-ca.crt
  ```
- **Linux (Debian/Ubuntu)**:
  ```bash
  sudo cp ~/.kokako/ca/kokako-ca.crt /usr/local/share/ca-certificates/kokako-ca.crt && sudo update-ca-certificates
  ```

---

## CLI & Headless Usage

Kokako supports GUI launch as well as CI/headless operation:

```bash
# Default ports (proxy :4272, mock/REST API :9090)
Kokako

# Custom ports & workspace paths
Kokako --proxy 4272 --mock 9090 --data ./mock_data --config ./conf.json

# Headless server-only mode (for CI pipelines)
Kokako --headless --proxy 4272 --mock 9090
```

### Chrome Companion Extension (`chrome-extension/`)
Manage mocks and modify HTTP request/response headers directly inside Google Chrome / Chromium / Brave / Edge:
- **Dual Transport**: Communicates over **Chrome Native Messaging (`dev.kokako.native_host`)** or **JSON-RPC 2.0 (`POST http://127.0.0.1:9090/api/rpc`)** with automatic fallback.
- **In-Browser Mock Builder**: Create instant Temp Mocks or persistent Group Mocks directly from the active tab or the **Kokako** DevTools panel (**Send as Mock**).
- **Live Request & Response Header Rules**: Add `SET`, `APPEND`, and `REMOVE` rules synchronized with both Kokako's proxy pipeline and Chrome `declarativeNetRequest`.
- **Install**: Open `chrome://extensions` → **Developer mode** → **Load unpacked** → select [`chrome-extension/`](chrome-extension/). Register Native Messaging via **Settings → Browser & Headers** inside Kokako or `./chrome-extension/native-host/install-native-host.sh <EXTENSION_ID>`.

### Automation REST & JSON-RPC API (`http://localhost:9090/api`)
Kokako preserves Lyrebird-compatible endpoints while adding HAR, Host Exclusion, Header Rules, and JSON-RPC 2.0 endpoints:
- `POST /api/rpc` (JSON-RPC 2.0 for Chrome Extension & Native Messaging: `system.*`, `flows.*`, `mocks.*`, `headers.*`, `exclusions.*`, `proxy.*`)
- `GET /api/status`, `GET/PUT /api/conf`
- `GET/DELETE /api/flow`, `POST /api/flow/save`, `POST /api/flow/{id}/replay`
- `GET/POST /api/har/export`
- `GET/POST /api/exclude_hosts`, `DELETE /api/exclude_hosts/{id}`
- `GET/POST /api/header_rules`, `PUT /api/header_rules/{id}/toggle`, `DELETE /api/header_rules/{id}`
- `GET/POST /api/temp_mocks`, `PUT /api/temp_mocks/{id}/toggle`, `DELETE /api/temp_mocks/{id}`
- `GET /api/tree`, `POST/GET/PUT/DELETE /api/group`, `POST/GET/PUT/DELETE /api/data`
- `PUT /api/mock/{id}/activate`, `PUT /api/mock/{id}/deactivate`, `POST /api/mock_by_name`
- `GET/PUT /api/mode`, `GET/PUT /api/diffmode`, `GET/PUT /api/bandwidth`
- `GET/POST/PUT/DELETE /api/checker`, `GET /api/event`, `GET /api/notice`, `GET /api/coverage`

---

## Building from Source

Requirements: **JDK 25 LTS** (Gradle **9.9.3** wrapper is included; built with **Kotlin 2.5.0** and **Compose Multiplatform 1.13.0**).

```bash
git clone https://github.com/KevinSJ/kokako.git
cd kokako

# Run ktlint (Kotlin + Compose rules) + unit & live HTTP/HTTPS MITM integration tests
./gradlew ktlintCheck check

# Launch desktop app
./gradlew :composeApp:run

# Build native platform package (.dmg on macOS, .deb on Linux)
./gradlew :composeApp:createDistributable
```

---

## License

Licensed under the [MIT License](LICENSE).
