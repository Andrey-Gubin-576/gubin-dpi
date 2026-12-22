# gubin-dpi

Android-приложение для обхода DPI-фильтрации и отдельный локальный WebSocket-прокси для Telegram. Пакет Android: `app.gubindpi`.

## Что умеет приложение

- Запускает локальный DPI-прокси вместе с HEV SOCKS5 tunnel через Android `VpnService`.
- Позволяет проверять и применять стратегии для YouTube и Discord; результаты могут зависеть от Wi-Fi/мобильной сети и оператора.
- Даёт отдельную настройку блокировки UDP/443 (QUIC), чтобы совместимые приложения могли перейти на TCP. Другой UDP-трафик обрабатывается отдельно.
- Запускает Telegram MTProto-over-WebSocket-прокси независимо от VPN. По умолчанию он слушает только loopback (`127.0.0.1:1444`) и предназначен для использования на том же устройстве.
- В настройках Telegram WS-прокси можно изменить локальный порт, адреса DC2/DC4, размер пула соединений, Cloudflare-маршрут и секрет, а также включить автозапуск.
- Проверяет GitHub Releases на наличие новой версии, предлагает скачать APK и передаёт его системному установщику Android после проверки SHA-256.
- Содержит нативные компоненты для `arm64-v8a` и `armeabi-v7a`.

Обход DPI не решает проблемы, вызванные недоступностью IP-адреса или маршрута, строгими IP-блокировками, неисправностью сети либо ограничениями самого сервиса. Результат зависит от оператора, региона, типа подключения и текущих правил фильтрации.

## Установка

Откройте [GitHub Releases](https://github.com/Andrey-Gubin-576/gubin-dpi/releases) и скачайте APK, соответствующий устройству:

- **Universal** — проще всего установить; содержит обе поддерживаемые ABI.
- **ARM64** (`arm64-v8a`) — для большинства современных Android-устройств.
- **ARMv7** (`armeabi-v7a`) — для 32-битных ARM-устройств.

Android может попросить разрешить установку приложения из выбранного источника. Устанавливайте только APK из официального раздела Releases этого репозитория.

## Сборка из исходников

### Требования

- JDK 21.
- Android SDK Platform 36 и Build Tools 36.
- Android NDK `27.0.12077973`.
- CMake `3.22.1` (компонент Android SDK).
- Для пересборки Telegram JNI из Rust: toolchain и Android targets из [`rust/rust-toolchain.toml`](rust/rust-toolchain.toml).

Установить компоненты SDK можно через `sdkmanager`:

```bash
sdkmanager "platforms;android-36" "build-tools;36.0.0" \\
  "ndk;27.0.12077973" "cmake;3.22.1"
```

Настройте `ANDROID_HOME` (или `ANDROID_SDK_ROOT`) на каталог Android SDK и используйте JDK 21.

### Команды

```bash
# Debug-сборка
./gradlew assembleDebug

# Release-сборка
./gradlew assembleRelease

# Проверки Android
./gradlew testDebugUnitTest lint
```

Gradle собирает HEV SOCKS5 tunnel для обеих ABI. Готовые Telegram JNI-библиотеки находятся в `app/src/main/jniLibs/`; для их пересборки на Linux/macOS используйте:

```bash
./scripts/build-tg-ws-android.sh
```

Скрипт требует toolchain, цели Android из `rust/rust-toolchain.toml` и переменную `ANDROID_NDK_HOME` (либо `ANDROID_NDK_ROOT`/`ANDROID_HOME`). Android APK после сборки находятся в `app/build/outputs/apk/`.

## Диагностика

### VPN сразу останавливается

Проверьте, что система разрешила VPN-подключение приложению. Ошибка JNI в старых сборках могла возникать из-за несовпадения нативного HEV-моста с методом Kotlin `TProxyService`; в исправлении устаревший upstream JNI-файл исключён из сборки, используется мост приложения. Если проблема повторяется в свежей сборке, укажите версию приложения, модель устройства и версию Android.

### Telegram подключается, но медиа загружается медленно или не загружается

Проблема может зависеть от доступности дата-центра Telegram и маршрута WS-прокси. Проверьте, повторяется ли она на Wi-Fi и мобильной сети.

Telegram-прокси работает отдельно от VPN; успешный запуск VPN сам по себе не подтверждает, что WS-прокси и маршрут медиа работают.

## Используемые проекты и лицензии

- Android-основа/ориентир: [ByeByeDPI](https://github.com/romanvht/ByeByeDPI).
- DPI-движок: [hufrea/byedpi](https://github.com/hufrea/byedpi).
- SOCKS5 tunnel: [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel).
- Telegram WS bridge: [valnesfjord/tg-ws-proxy-rs](https://github.com/valnesfjord/tg-ws-proxy-rs); Rust-исходники находятся в [`rust/`](rust/).

См. [`LICENSE`](LICENSE) и лицензионные уведомления в исходниках и сторонних компонентах.
