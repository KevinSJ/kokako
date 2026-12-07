# Contributing to Kokako

Thanks for your interest in improving Kokako! 

## Prerequisites
- JDK 25 (Temurin recommended; Gradle toolchains will use it automatically)
- Node.js 22+ (Chrome extension tests only)
- macOS or Linux

## Getting started
```bash
git clone https://github.com/KevinSJ/kokako.git
cd kokako
./gradlew :composeApp:run        # launch the desktop app
./gradlew check                  # lint + all tests
```

## Project structure
| Module | Purpose |
| --- | --- |
| `shared/src/commonMain` | Pure domain logic: models, filters, rule matching, templates, HAR |
| `shared/src/desktopMain` | JVM runtime: Netty MITM proxy, CA, Ktor API, SQLite, Rhino extensions, plugins |
| `composeApp` | Compose Desktop UI and controller |
| `chrome-extension` | Chrome MV3 extension + native messaging host |

See [AGENTS.md](AGENTS.md) for a more detailed map.

## Development workflow
1. Fork and create a branch: `feat/<short-name>` or `fix/<short-name>`.
2. Make your change **with tests**:
   - Pure logic → `shared/src/commonTest`
   - Proxy / API / storage / extensions → `shared/src/desktopTest`
   - UI → `composeApp/src/desktopTest` (Compose UI test APIs)
   - Chrome extension → `chrome-extension/tests`
3. Run before pushing:
   ```bash
   ./gradlew ktlintFormat ktlintCheck check
   node --test chrome-extension/tests/*.test.mjs
   ```
4. Optional: check coverage with `./gradlew koverHtmlReport`.
5. Open a PR against `main` with a clear description and screenshots for UI changes. CI must be green on Linux and macOS.

## Testing guidelines
- No real network access: spin up local servers on port `0`.
- Never read/write the real `~/.kokako`; use temporary directories.
- Keep tests deterministic and fast; long-running load/soak tests must be tagged and kept bounded.

## Commit messages
Use [Conventional Commits](https://www.conventionalcommits.org/): `feat:`, `fix:`, `test:`, `docs:`, `refactor:`, `chore:`.

## Security
Kokako handles TLS interception and a root CA. Please report vulnerabilities privately via GitHub Security Advisories rather than public issues. Changes to `ca/`, `api/`, `proxy/`, or `extension/` receive extra review.

## License
By contributing, you agree your contributions are licensed under the [MIT License](LICENSE).
