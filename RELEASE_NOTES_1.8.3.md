# gubin-dpi 1.8.3 — release notes

## Android packages

Application ID: `app.gubindpi`  
Version: `1.8.3` (version code `1830`)  
Display name: `gubin-dpi`

Three signed install packages are provided separately from the source archive:

- `gubin-dpi.apk` — universal, ARM64 + ARMv7;
- `gubin-dpi-arm64-v8a.apk` — ARM64 devices;
- `gubin-dpi-armeabi-v7a.apk` — 32-bit ARM devices.

## Changes in this prepared build

- Branded launcher icon featuring Andrey Gubin.
- Separate QUIC/UDP 443 blocking preference is passed into the native engine.
- Telegram WebSocket proxy is exposed locally on `127.0.0.1:1444` and is designed to be started independently from the VPN service.
- Release APKs contain the native libraries for each listed ABI and were verified for APK signature and 16 KB native ELF segment alignment.

## Verification status

Build/package validation completed: package identity, version, ABI contents, APK signatures, alignment, and presence of the expected native libraries. No real-device test against a Russian carrier/ISP, blocked YouTube/Discord/Telegram endpoint, or simultaneous VPN + proxy runtime test was performed. Do not interpret a successful build as a guarantee that a particular provider's blocks will be bypassed.

## SHA-256

```text
cbecba93aa86951a2103115da63e71a3bec94afdbf08c4dfe08b5a7ec0422dc5  gubin-dpi.apk
e8e652a7f2e0147f3608bd51c8d85fe922d824f4b351e2d6c01a625c594a19f4  gubin-dpi-arm64-v8a.apk
8180fb41595b1922cb5be02c42a181a22b09ab0b54a068870a753fc529dea547  gubin-dpi-armeabi-v7a.apk
```
