# Technology Stack — CloudStreamHub

## Core Platform & Languages
- **Primary Language (Providers & Core):** Kotlin (`2.3.0`, JVM target `1.8`)
- **Tooling & Automation Language:** Python 3 (`tools/`) and PowerShell (`.ps1` helper scripts)
- **Target Platform:** Android / CloudStream 3 (`minSdk 21`, `compileSdk 35`, `targetSdk 35`)
- **JDK:** JDK 17 or JDK 21

## Build System & Dependency Management
- **Build Tool:** Gradle (Kotlin DSL — `build.gradle.kts`, `settings.gradle.kts`) with auto-discovered provider subprojects
- **Android Gradle Plugin (AGP):** `8.7.3`
- **CloudStream Gradle Plugin:** `com.github.recloudstream:gradle:81b1d424d2`
- **Dependency Locking:** Gradle strict dependency locking (`LockMode.STRICT`, per-module `gradle.lockfile`)

## Core Libraries & Frameworks
- **CloudStream SDK:** `com.github.recloudstream.cloudstream:library:v4.8.0`
- **Concurrency:** `kotlinx-coroutines-android:1.7.3`
- **HTTP Client:** `com.github.Blatzar:NiceHttp:0.4.11`
- **HTML Parsing:** `org.jsoup:jsoup:1.18.3`
- **JSON Serialization:** `com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1`
- **Media Extraction:** `com.github.teamnewpipe:NewPipeExtractor:v0.25.2`

## Testing & Verification
- **JVM Unit Testing:** JUnit 4 (`4.13.2`), `kotlin-test`, `kotlinx-coroutines-test:1.7.3`
- **Repository Validators & Health Tooling (`tools/`):** `validate_repo.py`, `verify_version_bumps.py`, `dependency_verification_gate.py`, `provider_health.py`, `domain_health.py`, `live_provider_smoke.py`, `playback_verifier.py`
- **CI/CD & Distribution:** GitHub Actions (`.github/workflows/validate.yml`, `build.yml`, `provider-health.yml`, `upstream-intelligence.yml`), atomic `.cs3` & `plugins.json` publishing to the `builds` branch

## Configuration & Registry Surfaces
- **Provider Registry:** `config/providers.json`
- **Domain Allowlist & Fingerprints:** `config/domains.json`
- **Repository Manifest:** `repo.json`
