# Shared Test Fixtures

This directory contains sanitized, cross-platform test fixtures shared by Rust core crates (`iris-model`, `iris-core`, future `iris-parse`) and client integration tests (Android / Desktop).

## Guidelines

- **Sanitized only**: Never commit real third-party source URLs, tokens, cookies, or private credentials. Use `example.invalid` or `example.com` placeholders.
- **Deterministic**: Keep fixtures small, readable, and stable so unit tests and cross-platform contract checks stay fast and reproducible.

## Files

- `sample_tvbox_config.json`: Minimal TVBox-style configuration covering site types `0` (CMS XML), `1` (CMS JSON), `3` (JAR / JS / Python spiders), `4` (Type-4 HTTP), and `lives`.
- `sample_iptv.m3u`: Minimal M3U8/M3U playlist fixture with group titles and channel entries.
