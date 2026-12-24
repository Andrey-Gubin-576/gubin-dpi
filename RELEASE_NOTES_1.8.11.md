# gubin-dpi 1.8.11

Maintenance release following 1.8.10.

- Resolve cache misses synchronously through the selected DNS server; never silently fall back to system DNS when a custom resolver is selected.
- Use DNS-over-HTTPS for Cloudflare, Google Public DNS, Quad9, and Yandex DNS. Custom numeric DNS addresses remain unencrypted and are labeled as such in settings.
- Make a manual strategy the global fallback until an auto-test records a strategy for a particular network.
- Ignore duplicate same-boot boot broadcasts to avoid restarting services after Android 15 restores a stopped app.

