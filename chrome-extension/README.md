# Kokako Companion (Chrome Extension)

Create HTTP/HTTPS mocks, inspect captured flows, toggle Work/Diff modes, and inject or remove Request/Response headers directly inside Google Chrome / Chromium / Brave / Edge — synced live with the **Kokako** desktop app over **Chrome Native Messaging (`dev.kokako.native_host`)** or **HTTP JSON-RPC 2.0 (`http://127.0.0.1:9090/api/rpc`)**.

## Features
- **Mocks Tab**: Create instant Temporary Mocks or Persistent Group Mocks directly from your active Chrome tab URL, status, headers, and formatted JSON body, plus activate/deactivate mock groups.
- **Headers Tab**: Add Request/Response `SET`, `APPEND`, and `REMOVE` header rules with `*` wildcard or `regex:` URL matching and quick-fill presets (`Authorization`, `X-Debug-User`, `Access-Control-Allow-Origin`, `Cache-Control`).
- **Mirror to Chrome `declarativeNetRequest`**: Optionally applies your Kokako header rules directly inside Chrome's network stack as well as the Kokako proxy pipeline.
- **Flows Tab**: View captured Kokako flows (optionally filtered to the current tab's host), 1-click **Mock** from any captured flow, or 1-click **Exclude** host.
- **DevTools Panel ("Kokako")**: Inspect network calls directly in Chrome DevTools and click **Send as Mock** with full response status, headers, and body.
- **1-Click Chrome Proxy Routing**: Route Chrome traffic to Kokako's MITM proxy (`127.0.0.1:4272`) from the **Connect** tab.

## Loading Unpacked in Chrome
1. Start the Kokako desktop app (`./gradlew :composeApp:run` or the native `.dmg`/`.deb` installer).
2. Open `chrome://extensions` and enable **Developer mode**.
3. Click **Load unpacked** and select the `chrome-extension/` folder.
4. Click the **Kokako Companion** toolbar icon.

## Transport Modes
- **Auto (Default)**: Tries Chrome Native Messaging (`dev.kokako.native_host`) first and automatically falls back to HTTP JSON-RPC 2.0 (`http://127.0.0.1:9090/api/rpc`) if the native messaging manifest has not been installed yet.
- **Install Native Messaging Host**:
  - **From the desktop UI**: Copy your Extension ID from `chrome://extensions` (or the **Connect** tab), then open **Kokako → Settings → Browser & Headers → Install Native Host**.
  - **From the CLI**:
    ```bash
    ./chrome-extension/native-host/install-native-host.sh <EXTENSION_ID>
    # or via Kokako binary:
    Kokako --install-native-host <EXTENSION_ID>
    ```
