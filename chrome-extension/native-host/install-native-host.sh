#!/usr/bin/env bash
set -euo pipefail

EXT_ID="${1:-}"
if [ -z "$EXT_ID" ]; then
  echo "Usage: $0 <chrome-extension-id>"
  exit 1
fi

EXT_ID="${EXT_ID#chrome-extension://}"
EXT_ID="${EXT_ID%/}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HOST_SCRIPT="$SCRIPT_DIR/kokako_native_host.py"
chmod +x "$HOST_SCRIPT"

HOST_NAME="dev.kokako.native_host"

MANIFEST_JSON=$(cat <<EOF
{
  "name": "$HOST_NAME",
  "description": "Kokako Native Messaging Host (Chrome Companion RPC Bridge)",
  "path": "$HOST_SCRIPT",
  "type": "stdio",
  "allowed_origins": [
    "chrome-extension://$EXT_ID/"
  ]
}
EOF
)

if [ "$(uname -s)" = "Darwin" ]; then
  BASE="$HOME/Library/Application Support"
  DIRS=(
    "$BASE/Google/Chrome/NativeMessagingHosts"
    "$BASE/Chromium/NativeMessagingHosts"
    "$BASE/BraveSoftware/Brave-Browser/NativeMessagingHosts"
    "$BASE/Microsoft Edge/NativeMessagingHosts"
  )
else
  BASE="$HOME/.config"
  DIRS=(
    "$BASE/google-chrome/NativeMessagingHosts"
    "$BASE/chromium/NativeMessagingHosts"
    "$BASE/BraveSoftware/Brave-Browser/NativeMessagingHosts"
    "$BASE/microsoft-edge/NativeMessagingHosts"
  )
fi

for i in "${!DIRS[@]}"; do
  DIR="${DIRS[$i]}"
  if [ "$i" -lt 2 ] || [ -d "$(dirname "$DIR")" ]; then
    mkdir -p "$DIR"
    printf '%s\n' "$MANIFEST_JSON" > "$DIR/$HOST_NAME.json"
    echo "Installed $DIR/$HOST_NAME.json"
  fi
done
