# gubin-dpi 1.8.5 — device-confirmed VPN startup hotfix

Application ID: `app.gubindpi`

Version: `1.8.5` (version code `1850`)

Display name: `gubin-dpi`

## Fixes

- Fixed VPN startup failure caused by the bundled HEV tunnel library registering obsolete JNI method names that do not exist in the current Kotlin wrapper. The log reported `NoSuchMethodError` while loading `libhev-socks5-tunnel.so`; the native build now excludes that stale JNI bridge and uses the matching app-owned wrapper.
- Enabled info-level Telegram WS routing diagnostics (previously disabled by a hard-coded `--quiet`) so failed media/DC routes can be diagnosed from Android logs. Android log output omits the proxy secret and full Telegram proxy links.

## Validation status

- Rust formatting passed and all 100 Rust unit tests passed using the toolchain pinned in `rust/rust-toolchain.toml`.
- Android unit tests passed. Full debug lint (`lintAnalyzeDebug`) did not finish in this environment. Release assembly completed after excluding the stalled `lintVitalAnalyzeRelease`/`lintVitalReportRelease` checks.
- HEV libraries were freshly linked for `arm64-v8a` and `armeabi-v7a`. Checks of both outputs confirmed there is no `JNI_OnLoad` and no stale `TProxyStartService`/`TProxyStopService` registration.
- Telegram JNI libraries were rebuilt for both Android ABIs.
- Release APKs were built as version `1.8.5` (version code `1850`) for universal, `arm64-v8a`, and `armeabi-v7a`. The local release keystore credentials were unavailable to the final build, so the installable APK copies in `artifacts/` are signed with the Android debug key, not the release key. Their APK signatures and package/version metadata were verified. They are for testing only and cannot update an install signed with the production key.
- Production-key-signed APKs are not available; release signing must be rerun with the configured release keystore credentials. The full lint checks are also still outstanding.

The user-provided vivo I2405 log confirmed the JNI method mismatch as the cause of VPN startup failure. Telegram WS itself reported that it was listening. The attached log contained no session/media routing lines because logging was disabled, so media delivery still needs a post-update on-device check. No message content is logged; route logs may include Telegram DCs, hostnames, and IP addresses.
