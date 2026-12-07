---
name: build-and-test
description: Set up the Kokako build environment and run, filter, or diagnose its test suites (Gradle KMP desktop tests, Compose UI tests, Kover coverage, Chrome extension node tests). Use before committing or when a build/test fails.
---

# Build and test Kokako

1. **JDK**: requires JDK 25. Check `java -version`; if missing, install Temurin 25 (e.g. `sudo apt-get install temurin-25-jdk` via Adoptium repo) or rely on Gradle toolchain provisioning.
2. **Lint first** (cheapest failure): `./gradlew ktlintCheck`; fix with `./gradlew ktlintFormat`.
3. **Run tests**:
   - Engine: `./gradlew :shared:desktopTest` (includes `commonTest`)
   - UI: `./gradlew :composeApp:desktopTest` (Compose UI tests run headless via Skiko; on Linux CI with no display they still work with `-Djava.awt.headless=true` set in the test task)
   - Single class: `./gradlew :shared:desktopTest --tests 'dev.kokako.FuzzParsersTest'`
   - Extension: `node --test chrome-extension/tests/*.test.mjs`
   - Everything: `./gradlew check`
4. **Coverage**: `./gradlew koverHtmlReport` → `build/reports/kover/html/index.html`; `koverXmlReport` for CI.
5. **Diagnose failures**: open `*/build/reports/tests/desktopTest/index.html` or XML in `*/build/test-results/desktopTest/`. Use `--info` only for the failing task to save output.
6. **Smoke test**: `./gradlew :composeApp:run --args="--verify-startup"`.

Rules: tests must use temp dirs (never `~/.kokako`), bind servers to port 0, and avoid external network.
