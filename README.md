# 刷题岛 QuizIsland

[中文](#架构亮点) | **English**

Offline-first exam-prep quiz app for China's vocational college entrance exam (单招), built natively with **Kotlin + Jetpack Compose**.

## Highlights

- **Zero-bitmap figure pipeline** — every question figure is a geometric SVG (merged from semantic-generation, tracing and hand-drawn sources), shipped in 8 shards totaling **<1MB**. Figures render natively at intrinsic size mapped to screen density (280dp cap) — the "download figures" step is gone entirely.
- **Proprietary figure storage** — custom `QII1` magic + XOR obfuscation on disk, so gallery apps can't read private question figures.
- **Three-line downloads with resumable shards** — pack/figure shards support Range resume, strict 206/200 branch handling, per-shard sha256 verification driven by a `pack.parts.json` manifest, and automatic re-download when a server ignores Range (prevents corrupted archives).
- **Pack version governance** — version gating + content fingerprinting (sha256 over uid/stem/options/answer/analysis); upgrade imports auto-purge delisted papers and their orphan records (wrong-book entries, favorites, strictness overrides), while user-imported papers are never touched.
- **Own account system** — local auth service (Flask + SQLite) with email-code signup; cloud sync merges per-entry by LWW (`updatedAt` wins), with mutex-guarded single-flight token refresh to prevent spurious logouts.
- **Formula rendering** — JLatexMath engine with multi-delimiter recognition (`$...$`, `\(...\)`, `\[...\]`).
- **LAN peer sync** — device-to-device bank transfer, authenticated via pairing-issued session tokens.
- **Update delivery** — OTA manifest + sharded APK downloads over a Chromium channel (reliability under carrier TLS-fingerprint throttling).

## Build

- JDK 17 / Gradle 8.7 / Android SDK
- `./gradlew :app:assembleDebug`

## Scope of this repository

This repo contains the Android client source only. The question bank data, backend services (authsvc), and the figure/pack build pipelines are private assets and intentionally excluded.

## Roadmap

See [ROADMAP.md](ROADMAP.md) and [CHANGELOG.md](CHANGELOG.md).
