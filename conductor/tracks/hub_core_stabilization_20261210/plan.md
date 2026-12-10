# Implementation Plan — CloudStreamHub & Core Resolver Stabilization, Lean Testing & Release Verification

## Phase 1: Deep Audit & Defect Fixes (`core/` & `CloudStreamHub`)
- [ ] Task: Audit `core/resolvers` (`TorrentsDbResolver`, `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`, `TorrentTrackers`, `DebridConfig`), `SmartPlayEngine`, and `VidmolyTrExtractor`
  - [ ] Inspect full diff and new `TorrentsDbResolver.kt` for correctness, null/error handling, cancellation safety, bounded timeouts/caches, and header/URL integrity
  - [ ] Document verified defects or contract gaps (if any) before modifying code
- [ ] Task: Audit `CloudStreamHub` integration (`CloudStreamHub`, `CloudStreamHubPlugin`, `CloudStreamProviderRegistryAdapter`, `HubLinkSelection`, `HubSourceMemo`) and module `build.gradle.kts` version bumps
  - [ ] Verify resolver wiring, link selection/deduplication, and provider registry compatibility
  - [ ] Verify version bump consistency across touched provider `build.gradle.kts` files
- [ ] Task: Fix verified defects using TDD (Red -> Green -> Refactor)
  - [ ] For each verified bug/gap, write a minimal failing unit test capturing the exact broken invariant
  - [ ] Apply minimal, surgical fixes in `core/` or `CloudStreamHub` and confirm tests pass
- [ ] Task: Phase Verification & Checkpoint (Refer to workflow.md)

## Phase 2: Lean, High-Signal Test Suite Consolidation
- [ ] Task: Audit and streamline `core/src/test/kotlin/com/cloudstream/tr/core/resolvers/` (`SubtitlesResolverTest`, `TorrentResolversTest`)
  - [ ] Remove duplicate, overlapping, or low-signal assertions
  - [ ] Ensure each critical resolver contract (including `TorrentsDbResolver`, `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`) has concise, deterministic behavioral coverage
- [ ] Task: Audit and streamline `CloudStreamHub/src/test/kotlin/com/cloudstream/tr/hub/` (`CloudStreamHubTest`, `HubLinkSelectionTest`)
  - [ ] Trim bloated or redundant test cases while preserving high-signal assertions for link selection, fallback, and hub orchestration
  - [ ] Run targeted unit tests to verify fast, deterministic green execution
- [ ] Task: Phase Verification & Checkpoint (Refer to workflow.md)

## Phase 3: Full Repository Verification & Independent Review
- [ ] Task: Run deterministic repository validation and unit test suite
  - [ ] Run `python tools/validate_repo.py`
  - [ ] Run `.\gradlew.bat testDebugUnitTest --parallel --continue`
  - [ ] Check version bump invariant via `python tools/verify_version_bumps.py`
- [ ] Task: Build artifacts and verify plugin metadata consistency
  - [ ] Run `.\gradlew.bat make makePluginsJson`
  - [ ] Run `python tools/validate_repo.py --verify-artifacts`
- [ ] Task: Independent working-tree review and final hygiene check
  - [ ] Review `git status --short` and `git diff HEAD` for regressions, stray files, or contract drift
  - [ ] Fix any verified blocking review findings and re-verify
- [ ] Task: Phase Verification & Checkpoint (Refer to workflow.md)
