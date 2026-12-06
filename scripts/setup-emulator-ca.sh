#!/usr/bin/env bash
set -euo pipefail

# Kokako Root CA Setup Script for macOS Emulators (iOS Simulator & Android Emulator)
# Installs and trusts ~/.kokako/ca/kokako-ca.crt on booted iOS Simulators and/or
# running Android Emulators (including Android 14+ APEX Conscrypt system store support).

SCRIPT_NAME="$(basename "$0")"
DEFAULT_CERT_PATH="${HOME}/.kokako/ca/kokako-ca.crt"
DEFAULT_API_PORT="9090"
DEFAULT_PROXY_PORT="4272"

CERT_PATH="${DEFAULT_CERT_PATH}"
API_PORT="${DEFAULT_API_PORT}"
PROXY_PORT="${DEFAULT_PROXY_PORT}"
TARGET_IOS=false
TARGET_ANDROID=false
IOS_UDID=""
ANDROID_SERIAL=""
SET_PROXY=false
CLEAR_PROXY=false
UNINSTALL=false
DRY_RUN=false

# Colors when outputting to a terminal
if [[ -t 1 ]]; then
  C_RESET="\033[0m"
  C_BOLD="\033[1m"
  C_BLUE="\033[34m"
  C_GREEN="\033[32m"
  C_YELLOW="\033[33m"
  C_RED="\033[31m"
else
  C_RESET=""
  C_BOLD=""
  C_BLUE=""
  C_GREEN=""
  C_YELLOW=""
  C_RED=""
fi

info() { printf "%b[info]%b %s\n" "${C_BLUE}" "${C_RESET}" "$*"; }
ok()   { printf "%b[ok]%b   %s\n" "${C_GREEN}" "${C_RESET}" "$*"; }
warn() { printf "%b[warn]%b %s\n" "${C_YELLOW}" "${C_RESET}" "$*" >&2; }
err()  { printf "%b[err]%b  %s\n" "${C_RED}" "${C_RESET}" "$*" >&2; }

usage() {
  cat <<EOF
${C_BOLD}Kokako Emulator Root CA Setup (macOS — iOS Simulator & Android Emulator)${C_RESET}

Usage:
  ./scripts/${SCRIPT_NAME} [options]

Targets (if neither --ios nor --android is passed, both are attempted):
  --ios                     Install & trust Kokako CA on booted iOS Simulator(s)
  --android                 Install & trust Kokako CA on running Android Emulator(s)
  --ios-udid <udid>         Target a specific iOS Simulator UDID (implies --ios)
  --android-serial <serial> Target a specific Android Emulator serial, e.g. emulator-5554 (implies --android)

Certificate & Proxy options:
  --cert <path>             Path to Kokako Root CA PEM file (default: ~/.kokako/ca/kokako-ca.crt)
  --api-port <port>         Kokako API port for auto-downloading CA if file is missing (default: 9090)
  --set-proxy               Also configure Android Emulator global HTTP proxy to 10.0.2.2:<proxy-port>
  --proxy-port <port>       Kokako MITM proxy port used with --set-proxy (default: 4272)
  --clear-proxy             Reset Android Emulator global HTTP proxy (:0)
  --uninstall               Remove Kokako CA from Android Emulator(s) and/or reset iOS Simulator keychain
  --dry-run                 Print commands without modifying emulators
  -h, --help                Show this help message

Examples:
  # Install Kokako CA on all booted iOS Simulators and running Android Emulators
  ./scripts/${SCRIPT_NAME}

  # iOS Simulator only
  ./scripts/${SCRIPT_NAME} --ios

  # Android Emulator + configure HTTP proxy automatically (10.0.2.2:4272)
  ./scripts/${SCRIPT_NAME} --android --set-proxy

  # Clear Android Emulator proxy when done
  ./scripts/${SCRIPT_NAME} --android --clear-proxy
EOF
}

run_cmd() {
  if [[ "${DRY_RUN}" == true ]]; then
    printf "  [dry-run] %s\n" "$*"
    return 0
  fi
  "$@"
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --ios)
      TARGET_IOS=true
      shift
      ;;
    --android)
      TARGET_ANDROID=true
      shift
      ;;
    --ios-udid)
      [[ $# -ge 2 ]] || { err "--ios-udid requires a value"; exit 1; }
      TARGET_IOS=true
      IOS_UDID="$2"
      shift 2
      ;;
    --android-serial)
      [[ $# -ge 2 ]] || { err "--android-serial requires a value"; exit 1; }
      TARGET_ANDROID=true
      ANDROID_SERIAL="$2"
      shift 2
      ;;
    --cert)
      [[ $# -ge 2 ]] || { err "--cert requires a file path"; exit 1; }
      CERT_PATH="$2"
      shift 2
      ;;
    --api-port)
      [[ $# -ge 2 ]] || { err "--api-port requires a port number"; exit 1; }
      API_PORT="$2"
      shift 2
      ;;
    --proxy-port)
      [[ $# -ge 2 ]] || { err "--proxy-port requires a port number"; exit 1; }
      PROXY_PORT="$2"
      shift 2
      ;;
    --set-proxy)
      SET_PROXY=true
      shift
      ;;
    --clear-proxy)
      CLEAR_PROXY=true
      shift
      ;;
    --uninstall|--remove)
      UNINSTALL=true
      shift
      ;;
    --dry-run)
      DRY_RUN=true
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      err "Unknown option: $1"
      usage
      exit 1
      ;;
  esac
done

# Default to both iOS and Android if neither was explicitly chosen
if [[ "${TARGET_IOS}" == false && "${TARGET_ANDROID}" == false ]]; then
  TARGET_IOS=true
  TARGET_ANDROID=true
fi

if [[ "$(uname -s)" != "Darwin" && "${DRY_RUN}" == false ]]; then
  warn "This script is designed for macOS (Darwin). iOS Simulator requires Xcode on macOS; Android steps will still run if adb is installed."
fi

ensure_cert_file() {
  if [[ -f "${CERT_PATH}" ]]; then
    return 0
  fi

  # Try downloading from a running Kokako instance if curl is available
  if command -v curl >/dev/null 2>&1; then
    local url="http://127.0.0.1:${API_PORT}/api/ca/pem"
    info "Certificate not found at ${CERT_PATH}. Attempting download from ${url}..."
    if [[ "${DRY_RUN}" == true ]]; then
      printf "  [dry-run] mkdir -p \"%s\" && curl -fsSL \"%s\" -o \"%s\"\n" "$(dirname "${CERT_PATH}")" "${url}" "${CERT_PATH}"
      return 0
    fi
    mkdir -p "$(dirname "${CERT_PATH}")"
    if curl -fsSL --connect-timeout 2 "${url}" -o "${CERT_PATH}.tmp" && grep -q "BEGIN CERTIFICATE" "${CERT_PATH}.tmp"; then
      mv "${CERT_PATH}.tmp" "${CERT_PATH}"
      ok "Downloaded Kokako Root CA to ${CERT_PATH}"
      return 0
    else
      rm -f "${CERT_PATH}.tmp"
    fi
  fi

  err "Kokako Root CA not found at: ${CERT_PATH}"
  err "Launch Kokako at least once so it generates ~/.kokako/ca/kokako-ca.crt, or pass --cert <path>."
  exit 1
}

compute_android_cert_hash() {
  local cert="$1"
  if ! command -v openssl >/dev/null 2>&1; then
    err "openssl is required to compute the Android CA subject hash."
    exit 1
  fi
  local hash
  hash="$(openssl x509 -inform PEM -subject_hash_old -in "${cert}" -noout 2>/dev/null || true)"
  if [[ -z "${hash}" ]]; then
    hash="$(openssl x509 -inform PEM -subject_hash -in "${cert}" -noout)"
  fi
  printf "%s" "${hash}"
}

print_cert_summary() {
  if [[ -f "${CERT_PATH}" ]] && command -v openssl >/dev/null 2>&1; then
    local subject fp
    subject="$(openssl x509 -in "${CERT_PATH}" -noout -subject 2>/dev/null | sed 's/^subject=//')"
    fp="$(openssl x509 -in "${CERT_PATH}" -noout -fingerprint -sha256 2>/dev/null | sed 's/^.*=//')"
    info "Using Root CA: ${CERT_PATH}"
    [[ -n "${subject}" ]] && info "  Subject:     ${subject}"
    [[ -n "${fp}" ]]      && info "  SHA-256:     ${fp}"
  fi
}

setup_ios_simulators() {
  echo ""
  info "=== iOS Simulator (Xcode simctl) ==="
  if ! command -v xcrun >/dev/null 2>&1; then
    warn "xcrun not found (Xcode Command Line Tools required on macOS). Skipping iOS Simulator."
    return 0
  fi

  local udids=()
  if [[ -n "${IOS_UDID}" ]]; then
    udids+=("${IOS_UDID}")
  else
    while IFS= read -r line; do
      [[ -n "${line}" ]] && udids+=("${line}")
    done < <(xcrun simctl list devices booted 2>/dev/null | sed -n 's/.*(\([0-9A-Fa-f-]\{36\}\)) (Booted).*/\1/p')
  fi

  if [[ ${#udids[@]} -eq 0 ]]; then
    warn "No booted iOS Simulators found. Boot a simulator in Xcode (or Simulator.app) and re-run, or pass --ios-udid <UDID>."
    return 0
  fi

  for udid in "${udids[@]}"; do
    if [[ "${UNINSTALL}" == true ]]; then
      warn "Resetting keychain on iOS Simulator ${udid} (simctl only supports full keychain reset)..."
      run_cmd xcrun simctl keychain "${udid}" reset
      ok "Reset keychain for iOS Simulator ${udid}"
    else
      info "Installing & trusting Kokako Root CA on iOS Simulator ${udid}..."
      run_cmd xcrun simctl keychain "${udid}" add-root-cert "${CERT_PATH}"
      ok "Kokako Root CA trusted on iOS Simulator ${udid}"
    fi
  done

  if [[ "${UNINSTALL}" == false ]]; then
    info "Note: iOS Simulator shares macOS network proxy settings. Either:"
    info "  • Use Kokako Direct-Connect (no proxy needed): http://127.0.0.1:${API_PORT}/mock/https://..."
    info "  • Or enable macOS Web/Secure Web Proxy to 127.0.0.1:${PROXY_PORT} in System Settings → Network."
  fi
}

install_android_system_ca_api34_plus() {
  local serial="$1"
  local cert_hash_file="$2"
  local tmp_remote="/data/local/tmp/kokako-cacerts"

  info "  Detected Android 14+ (APEX Conscrypt). Mounting writable tmpfs overlay over system CA store..."
  if [[ "${DRY_RUN}" == true ]]; then
    printf "  [dry-run] adb -s %s push %s %s/%s && mount tmpfs overlay into /system/etc/security/cacerts & zygote namespaces\n" \
      "${serial}" "${CERT_PATH}" "${tmp_remote}" "${cert_hash_file}"
    return 0
  fi

  adb -s "${serial}" shell "rm -rf '${tmp_remote}' && mkdir -p -m 700 '${tmp_remote}'"
  adb -s "${serial}" shell "cp /apex/com.android.conscrypt/cacerts/* '${tmp_remote}/'"
  adb -s "${serial}" push "${CERT_PATH}" "${tmp_remote}/${cert_hash_file}" >/dev/null

  # Mount tmpfs over /system/etc/security/cacerts and propagate into zygote mount namespaces
  adb -s "${serial}" shell "
    set -e
    mount -t tmpfs tmpfs /system/etc/security/cacerts
    mv '${tmp_remote}/'* /system/etc/security/cacerts/
    chown root:root /system/etc/security/cacerts/*
    chmod 644 /system/etc/security/cacerts/*
    chcon u:object_r:system_file:s0 /system/etc/security/cacerts/* 2>/dev/null || true
    rmdir '${tmp_remote}' 2>/dev/null || true

    ZYGOTE_PIDS=\$(pidof zygote zygote64 2>/dev/null || true)
    for Z_PID in \$ZYGOTE_PIDS; do
      nsenter --mount=/proc/\$Z_PID/ns/mnt -- /bin/mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts 2>/dev/null || true
    done

    # Also update running app namespaces spawned from zygote
    APP_PIDS=\$(ps -o PID= -P \$ZYGOTE_PIDS 2>/dev/null || true)
    for A_PID in \$APP_PIDS; do
      nsenter --mount=/proc/\$A_PID/ns/mnt -- /bin/mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts 2>/dev/null || true
    done
  "
  ok "Installed Kokako Root CA (${cert_hash_file}) into Android 14+ system store on ${serial} (persists until emulator reboot)"
}

install_android_system_ca_legacy() {
  local serial="$1"
  local cert_hash_file="$2"
  local tmp_remote="/data/local/tmp/${cert_hash_file}"

  if [[ "${DRY_RUN}" == true ]]; then
    printf "  [dry-run] adb -s %s remount && adb -s %s push %s /system/etc/security/cacerts/%s\n" \
      "${serial}" "${serial}" "${CERT_PATH}" "${cert_hash_file}"
    return 0
  fi

  adb -s "${serial}" push "${CERT_PATH}" "${tmp_remote}" >/dev/null
  if adb -s "${serial}" remount >/dev/null 2>&1 && \
     adb -s "${serial}" shell "cp '${tmp_remote}' '/system/etc/security/cacerts/${cert_hash_file}' && chmod 644 '/system/etc/security/cacerts/${cert_hash_file}' && rm -f '${tmp_remote}'" 2>/dev/null; then
    ok "Installed Kokako Root CA (${cert_hash_file}) into /system/etc/security/cacerts on ${serial}"
    return 0
  fi

  # Fallback to tmpfs overlay if /system is read-only (e.g., emulator started without -writable-system)
  info "  /system is read-only; applying tmpfs overlay to /system/etc/security/cacerts..."
  adb -s "${serial}" shell "
    set -e
    mkdir -p -m 700 /data/local/tmp/kokako-cacerts
    cp /system/etc/security/cacerts/* /data/local/tmp/kokako-cacerts/
    mv '${tmp_remote}' '/data/local/tmp/kokako-cacerts/${cert_hash_file}'
    mount -t tmpfs tmpfs /system/etc/security/cacerts
    mv /data/local/tmp/kokako-cacerts/* /system/etc/security/cacerts/
    chown root:root /system/etc/security/cacerts/*
    chmod 644 /system/etc/security/cacerts/*
    chcon u:object_r:system_file:s0 /system/etc/security/cacerts/* 2>/dev/null || true
    rmdir /data/local/tmp/kokako-cacerts 2>/dev/null || true
  "
  ok "Installed Kokako Root CA (${cert_hash_file}) via tmpfs overlay on ${serial} (persists until emulator reboot)"
}

install_android_user_ca_fallback() {
  local serial="$1"
  warn "  adb root is unavailable on ${serial} (common on Google Play Store AVD images)."
  info "  Falling back to User CA installation via /sdcard/Download/kokako-ca.crt..."
  run_cmd adb -s "${serial}" push "${CERT_PATH}" /sdcard/Download/kokako-ca.crt
  run_cmd adb -s "${serial}" shell am start -a android.settings.SECURITY_SETTINGS >/dev/null 2>&1 || true
  ok "Pushed kokako-ca.crt to /sdcard/Download/kokako-ca.crt on ${serial}."
  info "  Finish on the emulator: Settings → Security → Encryption & credentials → Install a certificate → CA certificate → select kokako-ca.crt"
  info "  Tip: For automatic system-store trust without editing network_security_config.xml, use a 'Google APIs' (non-Play Store) AVD image."
}

setup_android_emulators() {
  echo ""
  info "=== Android Emulator (adb) ==="
  if ! command -v adb >/dev/null 2>&1; then
    # Check common macOS Android SDK location
    if [[ -x "${HOME}/Library/Android/sdk/platform-tools/adb" ]]; then
      export PATH="${HOME}/Library/Android/sdk/platform-tools:${PATH}"
    else
      warn "adb not found on PATH or in ~/Library/Android/sdk/platform-tools. Skipping Android Emulator."
      return 0
    fi
  fi

  local serials=()
  if [[ -n "${ANDROID_SERIAL}" ]]; then
    serials+=("${ANDROID_SERIAL}")
  else
    while IFS= read -r line; do
      [[ -n "${line}" ]] && serials+=("${line}")
    done < <(adb devices 2>/dev/null | awk '$1 ~ /^emulator-/ && $2 == "device" {print $1}')
  fi

  if [[ ${#serials[@]} -eq 0 ]]; then
    warn "No running Android Emulators found. Start an AVD from Android Studio (or 'emulator -avd <name>') and re-run, or pass --android-serial <serial>."
    return 0
  fi

  local cert_hash=""
  local cert_hash_file=""
  if [[ "${CLEAR_PROXY}" == false || "${UNINSTALL}" == true ]]; then
    if [[ -f "${CERT_PATH}" ]]; then
      cert_hash="$(compute_android_cert_hash "${CERT_PATH}")"
      cert_hash_file="${cert_hash}.0"
    fi
  fi

  for serial in "${serials[@]}"; do
    if [[ "${CLEAR_PROXY}" == true ]]; then
      info "Clearing global HTTP proxy on ${serial}..."
      run_cmd adb -s "${serial}" shell settings put global http_proxy :0
      ok "Cleared HTTP proxy on ${serial}"
      if [[ "${UNINSTALL}" == false && "${SET_PROXY}" == false ]]; then
        continue
      fi
    fi

    if [[ "${UNINSTALL}" == true ]]; then
      info "Removing Kokako CA and clearing HTTP proxy on ${serial}..."
      run_cmd adb -s "${serial}" shell settings put global http_proxy :0 || true
      run_cmd adb -s "${serial}" shell rm -f /sdcard/Download/kokako-ca.crt || true
      if [[ -n "${cert_hash_file}" ]]; then
        if [[ "${DRY_RUN}" == true ]]; then
          printf "  [dry-run] adb -s %s root && adb -s %s shell rm -f /system/etc/security/cacerts/%s\n" "${serial}" "${serial}" "${cert_hash_file}"
        elif adb -s "${serial}" root >/dev/null 2>&1; then
          adb -s "${serial}" wait-for-device >/dev/null 2>&1 || true
          adb -s "${serial}" remount >/dev/null 2>&1 || true
          adb -s "${serial}" shell "rm -f '/system/etc/security/cacerts/${cert_hash_file}'" 2>/dev/null || true
        fi
      fi
      ok "Cleanup complete on ${serial} (reboot emulator if tmpfs overlay was active)"
      continue
    fi

    local sdk_int="0"
    if [[ "${DRY_RUN}" == false ]]; then
      sdk_int="$(adb -s "${serial}" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r\n' || echo "0")"
    fi
    info "Configuring Android Emulator ${serial} (API ${sdk_int}, cert ${cert_hash_file:-<hash>.0})..."

    local has_root=false
    if [[ "${DRY_RUN}" == true ]]; then
      has_root=true
    else
      local root_out
      root_out="$(adb -s "${serial}" root 2>&1 || true)"
      if ! echo "${root_out}" | grep -qi "cannot run as root\|production builds"; then
        adb -s "${serial}" wait-for-device >/dev/null 2>&1 || true
        if [[ "$(adb -s "${serial}" shell id -u 2>/dev/null | tr -d '\r\n')" == "0" ]]; then
          has_root=true
        fi
      fi
    fi

    if [[ "${has_root}" == true ]]; then
      if [[ "${sdk_int}" -ge 34 ]]; then
        install_android_system_ca_api34_plus "${serial}" "${cert_hash_file}"
      else
        install_android_system_ca_legacy "${serial}" "${cert_hash_file}"
      fi
    else
      install_android_user_ca_fallback "${serial}"
    fi

    if [[ "${SET_PROXY}" == true ]]; then
      info "  Setting global HTTP proxy on ${serial} to 10.0.2.2:${PROXY_PORT}..."
      run_cmd adb -s "${serial}" shell settings put global http_proxy "10.0.2.2:${PROXY_PORT}"
      ok "Android Emulator ${serial} proxy set to 10.0.2.2:${PROXY_PORT} (clear later with --android --clear-proxy)"
    else
      info "  Tip: Re-run with --set-proxy to point ${serial} to 10.0.2.2:${PROXY_PORT}, or use Direct-Connect at http://10.0.2.2:${API_PORT}/mock/..."
    fi
  done
}

# Main execution
if [[ "${UNINSTALL}" == false && ! ( "${CLEAR_PROXY}" == true && "${SET_PROXY}" == false && "${TARGET_IOS}" == false ) ]]; then
  ensure_cert_file
  print_cert_summary
fi

if [[ "${TARGET_IOS}" == true ]]; then
  setup_ios_simulators
fi

if [[ "${TARGET_ANDROID}" == true ]]; then
  setup_android_emulators
fi

echo ""
ok "Done!"
