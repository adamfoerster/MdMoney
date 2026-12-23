# MdMoney — project adapter for the MdSuite pipeline

| Key | Value |
|---|---|
| App name | MdMoney |
| Package | `com.mdmoney` |
| Modules | `:composeApp`, `iosApp/` (Xcode) |
| Desktop target / source sets | **`jvm`** (not `desktop`) → `jvmMain`, `jvmTest`; also `jvmAndAndroidMain` |
| Tests (fast) | `./gradlew :composeApp:jvmTest` |
| **Gate** | `./gradlew :composeApp:jvmTest` (`VersionTest` checks version / CHANGELOG / iOS agreement) |
| Version lives in | `mdmoney.version` in `gradle.properties` + `MARKETING_VERSION` (Debug + Release) in `iosApp/iosApp.xcodeproj/project.pbxproj` |
| CHANGELOG style | Keep-a-Changelog: `## [Unreleased]`, `## [X.Y.Z] — YYYY-MM-DD` (em dash) |
| In-app release notes | **none yet** (G2) — publisher writes the site notes from CHANGELOG |
| Cache / writes | SQLite cache `data/CacheDb.kt` (`SCHEMA_VERSION` → drop & rebuild) |
| Test rules | Round-trip models: `FrontmatterRoundTripTest`, `LedgerMapperTest`; repo root from the `mdmoney.projectRoot` system property; money math always has hand-computed tests |
| Extra rules | Account identity = folder name, not `conta:`; amounts stored with dot, no trailing zeros (`formatAmount`); missing `type:` reads as expense; never touch the real vault — run with `-Duser.home=<scratch>` |
| Packages | `data/`, `domain/`, `importer/`, `platform/`, `ui/{components,i18n,screens,theme}` |
| Android release | `./gradlew :composeApp:bundleRelease :composeApp:assembleRelease` |
| Signing prefix | `mdmoney` (no `signingConfig` yet → publisher signs with jarsigner/apksigner) |
| Windows .exe | `./gradlew :composeApp:windowsExe` → `composeApp/build/windows/` (Windows version shifted to 1.x, per-user) |
| macOS .dmg | `./gradlew :composeApp:packageDmg` — **fails while 0.x** (macOS packageVersion is not shifted, G4) |
| Site page | `../obsidian/90. Assets/reinoeterno.online/MdMoney - novidades.md` |
| Build note | `org.gradle.configuration-cache=false` here — don't pass `--configuration-cache` |

## Convergence backlog
- [ ] **G1** Version key `mdmoney.version` → `app.version`, and add a `./gradlew verify` task wrapping `jvmTest`.
- [ ] **G2** No in-app release notes → add as in MdBible (3 languages + What's new sheet + test).
- [ ] **G3** Desktop target named `jvm` → `desktop` (source-set rename) to match the suite.
- [ ] **G4** macOS `packageVersion` not shifted for 0.x → use the shared `installerVersion` approach.
- [ ] **G5** `ui/screens` → `feature/<name>` with State/Action/Event + Root/Screen.
- [ ] **G6** Android release has no `signingConfig` → read `mdmoney.*` Gradle properties.
