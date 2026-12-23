# gubin-dpi 1.8.10

Maintenance release following 1.8.9.

- Preserve explicit manual strategy selections across auto-testing and network changes.
- Validate VPN app allowlists and apply DNS/IPv6 preferences consistently.
- Run direct DNS/DoH lookups asynchronously so the synchronous native resolver callback returns immediately; an uncached lookup falls through to the native resolver while the answer is cached for subsequent requests.
- Respect saved Telegram proxy state across service restarts; exclude its preferences from backup.
- Keep delayed boot autostart and restrict internal VPN toggle activity access.
- Refresh the launcher icon around the original, unretouched Gubin portrait.
- Add Rust/JNI and Android checks to the release workflow.

This is a source-level summary; verify the tagged build and release signing before distribution.
