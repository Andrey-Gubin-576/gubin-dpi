# gubin-dpi 1.8.4 — code-review update

Application ID: `app.gubindpi`

Version: `1.8.4` (version code `1840`)

Display name: `gubin-dpi`

## Fixes

- Tightened proxy-test response accounting: incomplete known-length responses and body read failures no longer count as successful checks. Large bodies are read only to a bounded prefix; timeouts, request counts, and concurrency are clamped to safe limits.
- Added cancellation-triggered connection teardown so stopping a strategy test can interrupt a blocked HTTP read instead of waiting only for its timeout.
- Hardened the direct-IP DoH bridge: API 21–23-compatible TLS hostname verification, bounded response/cache sizes, HTTP status and DNS response validation, safer DNS name parsing, and guaranteed socket cleanup.
- QUIC blocking now covers UDP/443 over both IPv4 and IPv6; corrected a mismatched C log format for TLS record sizes.
- Hardened the independent Telegram WS service against stale “running” preferences and fast start/stop races; it retries brief native shutdown transitions and reports startup errors while cleaning up its foreground service.
- Made dynamic status receivers app-only, preventing other apps from spoofing VPN/proxy status broadcasts. The toggle activity remains exported for Android launcher shortcuts.
- Fixed Android API compatibility/lint issues for the declared API 21 minimum and moved the new UI copy into string resources.

## Checks run

- Android unit tests: 7 passed (DoH DNS parser, proxy-response completeness, bounded read budgets).
- Android lint: successful.
- Rust host tests: 100 passed.
- Android Telegram JNI release libraries rebuilt for `arm64-v8a` and `armeabi-v7a` from the checked-in Rust sources; no source/binary mismatch was detected.
- Native C/NDK sources compiled for both ABI targets during Gradle checks.

No Android emulator or physical device was attached. VPN/proxy coexistence, start/stop behavior on-device, and performance against a Russian ISP were not runtime-tested; this release is not a guarantee of bypassing any particular network block.
