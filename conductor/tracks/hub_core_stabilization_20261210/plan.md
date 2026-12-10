# Implementation Plan — CloudStreamHub & Core Resolver Stabilization, Lean Testing & Release Verification

## Phase 1: Deep Audit & Defect Fixes (`core/` & `CloudStreamHub`)
- [x] Task: Audit `core/resolvers` (`TorrentsDbResolver`, `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`, `TorrentTrackers`, `DebridConfig`), `SmartPlayEngine`, and `VidmolyTrExtractor`
  - [x] Inspect full diff and new `TorrentsDbResolver.kt` for correctness, null/error handling, cancellation safety, bounded timeouts/caches, and header/URL integrity
  - [x] Document verified defects or contract gaps (if any) before modifying code
- [x] Task: Audit `CloudStreamHub` integration (`CloudStreamHub`, `CloudStreamHubPlugin`, `CloudStreamProviderRegistryAdapter`, `HubLinkSelection`, `HubSourceMemo`) and module `build.gradle.kts` version bumps
  - [x] Verify resolver wiring, link selection/deduplication, and provider registry compatibility
  - [x] Verify version bump consistency across touched provider `build.gradle.kts` files
- [x] Task: Fix verified defects using TDD (Red -> Green -> Refactor)
  - [x] For each verified bug/gap, write a minimal failing unit test capturing the exact broken invariant
  - [x] Apply minimal, surgical fixes in `core/` or `CloudStreamHub` and confirm tests pass
- [x] Task: Phase Verification & Checkpoint (Refer to workflow.md)

## Phase 2: Lean, High-Signal Test Suite Consolidation
- [x] Task: Audit and streamline `core/src/test/kotlin/com/cloudstream/tr/core/resolvers/` (`SubtitlesResolverTest`, `TorrentResolversTest`)
  - [x] Remove duplicate, overlapping, or low-signal assertions
  - [x] Ensure each critical resolver contract (including `TorrentsDbResolver`, `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`) has concise, deterministic behavioral coverage
- [x] Task: Audit and streamline `CloudStreamHub/src/test/kotlin/com/cloudstream/tr/hub/` (`CloudStreamHubTest`, `HubLinkSelectionTest`)
  - [x] Trim bloated or redundant test cases while preserving high-signal assertions for link selection, fallback, and hub orchestration
  - [x] Run targeted unit tests to verify fast, deterministic green execution
- [x] Task: Phase Verification & Checkpoint (Refer to workflow.md)

## Phase 3: Full Repository Verification & Independent Review
- [x] Task: Run deterministic repository validation and unit test suite
  - [x] Run `python tools/validate_repo.py`
  - [x] Run `.\gradlew.bat testDebugUnitTest --parallel --continue`
  - [x] Check version bump invariant via `python tools/verify_version_bumps.py`
- [x] Task: Build artifacts and verify plugin metadata consistency
  - [x] Run `.\gradlew.bat make makePluginsJson`
  - [x] Run `python tools/validate_repo.py --verify-artifacts`
- [x] Task: Independent working-tree review and final hygiene check
  - [x] Review `git status --short` and `git diff HEAD` for regressions, stray files, or contract drift
  - [x] Fix any verified blocking review findings and re-verify
- [x] Task: Phase Verification & Checkpoint (Refer to workflow.md)

## Phase: Review Fixes
- [x] Task: Apply review suggestions a2f3eee
