# AGENTS.md

Guidance for AI coding agents working on Kokako (Kotlin Multiplatform / Compose Desktop HTTP(S) MITM proxy + mock workbench).

## Layout
- `shared/` — engine (no UI). `commonMain`: pure domain logic (models, filters, matching, templates, HAR). `desktopMain`: JVM runtime — Netty proxy (`proxy/`), BouncyCastle CA (`ca/`), Ktor API (`api/`), SQLite events (`store/`), mock Data Manager (`dm/`), Rhino JS extensions (`extension/`), plugins, native-messaging RPC (`rpc/`).
- `composeApp/` — Compose Desktop UI. `commonMain/ui`: screens, components, `KokakoUiState`. `desktopMain`: `Main.kt`, `KokakoController` (wires runtime ↔ UI), tray, shortcuts.
- `chrome-extension/` — MV3 extension + Python native host; tests via `node --test`.
- `scripts/setup-emulator-ca.sh` — installs the CA into Android emulators.
- Runtime data lives in `~/.kokako/` (CA, mock_data, checkers, events.db). Tests must never touch the real home dir — use temp dirs.

## Commands (JDK 25 toolchain required)
```bash
./gradlew ktlintCheck                      # lint (ktlint + Compose rules) — must pass
./gradlew ktlintFormat                     # auto-fix lint
./gradlew check                            # all tests + lint
./gradlew :shared:desktopTest              # engine tests
./gradlew :composeApp:desktopTest          # UI tests
./gradlew koverHtmlReport                  # coverage → build/reports/kover/html
node --test chrome-extension/tests/*.test.mjs
./gradlew :composeApp:run --args="--verify-startup"   # headless startup smoke test
```

## Conventions
- Kotlin official style, enforced by ktlint; trailing commas; no wildcard imports.
- Put platform-independent logic in `shared/commonMain` and test it in `commonTest`.
- Servers in tests bind to port `0` (ephemeral) and are stopped in `finally`/`@AfterTest`.
- Every behavior change ships with a test. Keep tests deterministic (no real network; use local Netty/Ktor servers).
- Security-sensitive areas (`ca/`, `api/` CORS/binding, `extension/` sandbox, `proxy/` binding): see `.agents/skills/security-review`.
- Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`).

## Skills
Project skills live in `.agents/skills/<name>/SKILL.md`:
- `build-and-test` — environment setup, running/diagnosing the test suites.
- `add-engine-feature` — adding proxy/mock/extension features end-to-end (engine → API → UI → tests).
- `security-review` — checklist for changes to proxy, CA, API, and script sandbox.
