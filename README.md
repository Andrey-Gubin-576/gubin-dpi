# gubin-dpi для Android

Android-приложение для локального обхода DPI-блокировок и отдельного WebSocket-прокси Telegram. Идентификатор приложения: `app.gubindpi`; название в Android: **gubin-dpi**.

## Возможности

- **DPI-обход через VPN** на устройстве: локальные ByeDPI и hev SOCKS5 tunnel, IPv4 DNS mapping, IPv4 DoH-резолвер с системным DNS fallback.
- **Адаптация стратегий**: тестирует активные списки YouTube, реальные `googlevideo`-хосты и Discord по пять запросов на домен, сохраняет лучший завершившийся вариант отдельно для Wi‑Fi/мобильной сети.
- **QUIC**: по умолчанию UDP/443 пропускается напрямую; отдельный переключатель может блокировать UDP/443, чтобы клиент перешёл на TCP. Остальной UDP проходит через SOCKS5, в том числе голосовой трафик Discord.
- **Telegram WS-прокси** запускается/останавливается независимо от VPN на `127.0.0.1:1444`; кнопки формируют ссылку для Telegram и копируют её.
- Пакеты для `arm64-v8a` и `armeabi-v7a`; все ELF-сегменты нативных библиотек собраны с выравниванием 16 КБ.

VPN-режим использует Android `VpnService` только для локальной маршрутизации: приложение не является удалённым VPN, не шифрует весь интернет-трафик и не скрывает внешний IP. DPI-десинхронизация не обходит блокировку, установленную только по IP/маршруту (например, строгий белый список). Результат зависит от оператора, региона, типа сети и текущих правил фильтрации.

## Сборка

Требуются JDK 21, Android SDK Platform 36, Android Build Tools 36, NDK `27.0.12077973`, CMake `3.22.1` и Rust toolchain из `rust/rust-toolchain.toml` (для пересборки Telegram JNI). Готовые `libtg_ws_proxy_jni.so` для двух Android ABI включены в `app/src/main/jniLibs/`; hev-библиотека собирается Gradle/NDK в `build/generated/jniLibs/`.

```bash
./gradlew assembleRelease
```

APK появятся в `app/build/outputs/apk/release/`: universal-вариант и отдельные ABI-варианты. Без переменных подписи Gradle выдаёт неподписанные APK; локально подписать их можно, передав `GUBIN_RELEASE_STORE_FILE`, `GUBIN_RELEASE_STORE_PASSWORD`, `GUBIN_RELEASE_KEY_ALIAS` и `GUBIN_RELEASE_KEY_PASSWORD` через окружение. Секреты не храните в Git и не передавайте через аргументы командной строки. Для пересборки Rust JNI-библиотек на Linux/macOS с Android NDK:

```bash
./scripts/build-tg-ws-android.sh
```

Скрипт требует установленный Rust Android toolchain и `ANDROID_NDK_HOME` (или `ANDROID_NDK_ROOT`/`ANDROID_HOME`). Для обычной пересборки Gradle Rust-компиляция не нужна, пока используются включённые JNI-библиотеки.

## Готовые подписанные APK

Подписанные установочные пакеты публикуются во вкладке [GitHub Releases](https://github.com/Andrey-Gubin-576/gubin-dpi/releases): universal APK для обоих ABI и отдельные варианты для ARM64 и ARMv7. Все три пакета используют один сертификат подписи. Закрытый keystore и пароль нельзя добавлять в GitHub; сохраните резервную копию ключа в безопасном месте, чтобы подписывать им будущие обновления.

## Состав и лицензии

- Основа Android-приложения основана на ByeByeDPI Android; см. `LICENSE` и исходные уведомления.
- DPI-движок: [hufrea/byedpi](https://github.com/hufrea/byedpi).
- VPN SOCKS5 tunnel: [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel).
- Telegram WS bridge: [valnesfjord/tg-ws-proxy-rs](https://github.com/valnesfjord/tg-ws-proxy-rs), Rust-исходники находятся в `rust/`.

## Проверка и ограничения тестирования

Release APK проверен `apksigner`, содержит `libbyedpi.so`, `libhev-socks5-tunnel.so` и `libtg_ws_proxy_jni.so` для обеих архитектур; ELF LOAD alignment — `0x4000`. В среде сборки нет Android-эмулятора с `/dev/kvm` и нет доступа к мобильным сетям российских операторов, поэтому реальную работу стратегий на конкретном ISP/регионе необходимо проверить на устройстве.
