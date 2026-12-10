# Product Guidelines — CloudStreamHub

## Voice & Language
- **User-Facing Content (CloudStream UI, README, Issue Templates):** Clear, concise, natural Turkish (`tr`). Category names, quality/audio tags (e.g., `Türkçe Dublaj`, `Türkçe Altyazı`), and user-visible descriptions should remain consistent across providers.
- **Technical Artifacts (Code, Identifiers, Logs, Commits, Tests, Specs):** Concise, precise technical English. Avoid mixing Turkish identifiers into Kotlin/Python codebases.

## UX & Streaming Quality Principles
- **Predictable Source Labeling:** Stream links exposed in `loadLinks()` and `CloudStreamHub` must clearly identify source provider, quality, and audio/subtitle type so users can make informed choices quickly.
- **Fast Failure & Non-Blocking Aggregation:** Federated search and source resolution in `CloudStreamHub` must bound timeouts and concurrency so one slow or dead provider never stalls the entire catalog or link list.
- **Clean Metadata Presentation:** Titles, years, episode numbers, and posters should be normalized and deduplicated before display. Avoid leaking raw HTML entities, ad strings, or broken relative URLs.
- **Graceful Degradation:** When a provider domain rotates, blocks requests, or loses an extractor, fail transparently without crashing CloudStream 3 or silently returning unrelated content.

## Truthful Status & Reporting Semantics
- **Evidence Over Assumptions:** Never label a provider as working based solely on compilation, HTTP 200, or iframe discovery. Report verified states explicitly: `IMPLEMENTED_WORKING`, `DEGRADED`, `BLOCKED_WITH_EVIDENCE`, or `DEAD_WITH_EVIDENCE`.
- **Layer-Accurate Diagnostics:** Health reports and issues must pinpoint the exact failing layer (domain resolution, search/main-page parsing, detail parsing, `loadLinks`, extractor, headers/referer, manifest, segment retrieval, or player compatibility).
- **Low-Noise Maintenance:** Disabled providers must not generate repetitive health/issue churn, and issue closure requires evidence that the originally failing layer recovered.

## Safety & Trust Standards
- **Public & Reproducible Sources:** Only integrate public, reproducible streaming sources. Never commit short-lived tokens, user credentials, private cookies, or static `.m3u8` URLs.
- **Domain Verification:** Protect end users against hijacked domains through `config/domains.json` allowlisting and content fingerprinting rather than blind redirect following.
