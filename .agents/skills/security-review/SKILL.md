---
name: security-review
description: Security checklist for Kokako changes touching the MITM proxy, root CA, Ktor API/CORS, native messaging, or the Rhino JS extension sandbox. Use when reviewing or modifying shared/src/desktopMain/kotlin/dev/kokako/{proxy,ca,api,rpc,extension}.
---

# Security review checklist

Kokako intercepts TLS and owns a trusted root CA — treat these areas as high risk.

- **Network binding** (`proxy/KokakoProxyServer.kt`, `api/KokakoApiServer.kt`): prefer `127.0.0.1`; LAN exposure must be explicit/opt-in. No new listeners on `0.0.0.0` without access control.
- **API**: no `anyHost()` CORS for new routes; state-changing routes need auth/origin checks; validate `Host` header (DNS rebinding); never return CA private key material.
- **CA** (`ca/CertificateAuthority.kt`): private key files must be owner-only (0600, dir 0700); never log keys; leaf certs ≤ 397 days; keep SHA-256+.
- **Extensions** (`extension/ExtensionEngine.kt`): scripts are untrusted — no Java class access (`ClassShutter`/`initSafeStandardObjects`), bounded execution time, errors must not crash the proxy pipeline.
- **Native messaging** (`rpc/`): validate allowed extension origins and message sizes.
- **Input parsing**: authority/host parsing, codecs (gzip/brotli/zstd), JSONPath and rule parsing must not throw uncaught or allocate unbounded memory (zip bombs, 32 MB aggregator limit).
- **Paths**: mock data / snapshot (`.lb`) import must reject path traversal (`..`, absolute paths).
- **Tests**: add a negative test in `shared/src/desktopTest/.../SecurityTest.kt` for each fix. Known open gaps are documented there as `@Ignore`d tests — un-ignore when fixed.
