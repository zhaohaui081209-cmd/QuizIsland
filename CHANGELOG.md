# Changelog

All notable changes. Format: version (versionCode) — date.

## 1.85 (178) — 2026-12-24

Security & reliability release: full source audit (41 findings), all fixed.

- **Security**: LAN peer-sync now requires pairing-issued session tokens on every route; JSON escaping hardened.
- **Cloud sync**: per-entry LWW merge (updatedAt wins) instead of whole-blob overwrite — local progress no longer silently reverted; token refresh single-flight (mutex) prevents concurrent-refresh logouts; push debounce + dirty-flag retry; sync uses content fingerprints instead of question counts.
- **Downloads**: resumable GET distinguishes 206/200 (prevents corrupted pack when server ignores Range); shard manifest `pack.parts.json` with per-part sha256; DownloadManager polling timeout; figure caches cleared on pack version change (fixes "figure data corrupted" after pool upgrade).
- **Import**: delisted-paper cleanup restricted to official-pack sources; content fingerprint now covers options and part fields.
- **UI**: exam resume keys by question uid (survives reorder); completed sessions no longer write resume state; weekly report timeline ordered old→new; WebView console null-safety; concurrent image fetches deduplicated correctly (waiter list); player listener lifecycle fixed; stats refresh on answer; voice-recording temp files cleaned on failure.
- **Formulas**: `\(...\)` and `\[...\]` delimiters recognized (previously only `$...$`), fixing raw LaTeX display for ~2,700 questions.

## 1.84 (177) — 2026-12-23

- Upgrade import auto-removes locally stored papers absent from the pack (delisted subjects/questions).
- Pack v5: 20,904 questions / 421 papers (figure-revolution final cut).

## 1.83 (176) — 2026-12-23

- SVG figures render at intrinsic size (density-mapped, 280dp cap) instead of stretching to full width.
