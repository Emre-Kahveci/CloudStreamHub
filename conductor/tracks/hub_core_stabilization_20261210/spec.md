# Specification — CloudStreamHub & Core Resolver Stabilization, Lean Testing & Release Verification

## Overview
Audit, stabilize, and verify the in-flight enhancements across `CloudStreamHub`, `core/resolvers` (including the new `TorrentsDbResolver`, updated `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`, `TorrentTrackers`, `DebridConfig`), `core/streaming/SmartPlayEngine`, `core/extractors/VidmolyTrExtractor`, and affected provider module version bumps (`*/build.gradle.kts`). Alongside fixing any defects or edge-case gaps uncovered during the audit, streamline the related unit test suites so they follow a **minimum necessary, high-signal** testing philosophy—eliminating redundant or low-value assertions while ensuring every critical contract and edge case is provably covered.

## Functional Requirements
1. **Code & Contract Audit (`CloudStreamHub` + `core/`):**
   - Inspect all modified and new files (`TorrentsDbResolver`, `TorrentioResolver`, `FourKhubResolver`, `SubtitlesResolver`, `TorrentTrackers`, `DebridConfig`, `SmartPlayEngine`, `VidmolyTrExtractor`, `CloudStreamHub`, `CloudStreamHubPlugin`, `CloudStreamProviderRegistryAdapter`, `HubLinkSelection`, `HubSourceMemo`).
   - Identify and fix correctness bugs, cancellation/concurrency issues, error-masking catch blocks, unbounded caches/retries, malformed URL/header/referer handling, or contract mismatches.
2. **Lean, High-Signal Unit Test Suite:**
   - Review `CloudStreamHubTest`, `HubLinkSelectionTest`, `SubtitlesResolverTest`, `TorrentResolversTest` (and any closely affected tests).
   - Remove redundant, overlapping, or brittle tests that inflate maintenance cost without proving distinct behavior.
   - Ensure each remaining or added test targets a real behavioral invariant (e.g., resolver parsing/filtering, subtitle fallback/ranking, hub link selection, error boundaries) with minimal, readable assertions.
3. **Module Version Bump & Inventory Consistency:**
   - Verify all modified `*/build.gradle.kts` version bumps align with actual `core/` and `CloudStreamHub` changes and satisfy `tools/verify_version_bumps.py` without unnecessary drift.

## Non-Functional Requirements
- **Performance & Resource Discipline:** Preserve bounded timeouts, bounded caches, non-blocking coroutines, and low allocation overhead on link resolution hot paths.
- **Safety & Hygiene:** No hardcoded secrets/tokens/cookies, no silent exception swallowing, and strict adherence to Gradle dependency locking (`LockMode.STRICT`).
- **Maintainability:** Minimal, surgical diffs; no unrelated refactoring outside the touched surfaces.

## Acceptance Criteria
- [ ] All defects and contract gaps identified in the `CloudStreamHub` and `core/` diff are fixed cleanly.
- [ ] Related unit tests are concise, non-redundant, and high-signal, proving core behaviors without bloat.
- [ ] `python tools/validate_repo.py` passes with zero errors.
- [ ] `.\gradlew.bat testDebugUnitTest --parallel --continue` passes completely.
- [ ] `.\gradlew.bat make makePluginsJson` succeeds and `python tools/validate_repo.py --verify-artifacts` passes.
- [ ] Version bump invariants (`tools/verify_version_bumps.py`) are satisfied.
- [ ] Independent review of `git diff HEAD` confirms no blocking regressions or untracked artifacts.

## Out of Scope
- Adding brand-new provider modules or unrelated UI/catalog features.
- Rewriting untouched providers or running live device/Media3 manual playback tests (classified as `MANUAL_REQUIRED` if needed later).
- Pushing to remote branches or modifying GitHub issues/PRs.
