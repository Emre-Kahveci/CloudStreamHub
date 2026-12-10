# Product Definition — CloudStreamHub

## Overview
CloudStreamHub (CloudStream TR Extensions Repository) is a modern, testable, and automatically built Turkish provider repository for CloudStream 3. It unifies movie, TV series, anime, and documentary providers under a shared `core/` infrastructure (extractors, resolvers, domain allowlisting, concurrency, streaming) and a TMDB-powered federated **CloudStreamHub** aggregator plugin. The repository prioritizes runtime link resolution, domain hijack protection, and end-to-end playback-verification-driven CI/CD pipelines to deliver reliable, maintainable streaming.

## Target Users
- **End Users (CloudStream 3 Users):** Turkish-speaking viewers looking for reliable, single-click installable plugins (`repo.json` / `.cs3` artifacts) across movies, series, anime, cartoons, and documentaries.
- **Aggregator Users:** Viewers who prefer discovering content via TMDB and aggregating streams across all enabled Turkish providers through the `CloudStreamHub` super-plugin.
- **Maintainers & Contributors:** Developers maintaining provider modules, shared extractors/resolvers, domain registries, and automated health/playback verification tooling.

## Core Capabilities
- **Federated Aggregator (`CloudStreamHub`):** TMDB-based catalog discovery, cross-provider matching (`HubMatchingEngine`), link selection/memoization (`HubLinkSelection`, `HubSourceMemo`), and external player/torrent readiness support.
- **Modular Provider Ecosystem:** Auto-discovered Gradle provider modules (`settings.gradle.kts`) covering movies, series, anime, Asian dramas, and documentaries, controlled via `config/providers.json`.
- **Shared Core Infrastructure (`core/`):** Centralized extractors, resolvers (including torrent/debrid/subtitle resolvers), `SmartPlayEngine`, concurrency helpers, diagnostics, and network/domain utilities.
- **Runtime Link Resolution & Domain Safety:** On-demand `loadLinks()` resolution with no committed ephemeral stream URLs; allowlisted runtime domain resolution and content fingerprinting via `config/domains.json`.
- **Truthful Health & Playback Verification:** Multi-tier static validation, unit tests, domain/provider health tooling, and playback verification (`tools/validate_repo.py`, `tools/provider_health.py`, `tools/playback_verifier.py`) with atomic publishing to the `builds` branch.

## Non-Goals
- Hosting media files or committing static/ephemeral `.m3u8` / CDN stream URLs.
- Maintaining unverified or silently broken providers as "working" without playback-layer evidence.

## Success Criteria
- Enabled providers stay consistent across `config/providers.json`, `build/plugins.json`, and built `.cs3` artifacts.
- All automated validation gates (`validate_repo.py`, unit tests, version bump checks, dependency locking) pass before publishing.
- Provider health and playback issues are classified accurately by layer (discovery -> load -> loadLinks -> extractor -> manifest -> segments -> player).
